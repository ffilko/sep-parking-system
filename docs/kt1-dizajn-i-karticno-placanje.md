# KT1: dizajn sistema, dijagram sekvenci i model podataka

Dokument opisuje ono što je trenutno u kodu, sa naglaskom na plaćanje platnom karticom.

## 1. Dizajn sistema

Tri nezavisna sistema, svaki sa svojom bazom. Nijedan ne čita tuđu bazu: razgovaraju samo preko HTTPS API-ja.

```mermaid
flowchart LR
    kupac([Kupac u pregledaču])
    mobilna([Mobilna aplikacija banke])

    subgraph Parking
        pfe[Parking frontend<br/>React, :5173]
        pbe[Parking backend<br/>Spring Boot, :8444]
        pdb[(parking_db)]
    end

    subgraph PSP
        sfe[PSP frontend<br/>React, :5174]
        sbe[PSP backend<br/>Spring Boot, :8443]
        sdb[(psp_db)]
    end

    subgraph Banka
        bbe[Banka prodavca i kupca<br/>Spring Boot, :8445]
        bdb[(bank_db)]
    end

    kurs[openexchangerates.org]

    kupac --> pfe
    kupac --> sfe
    kupac -->|forma za karticu, QR stranica| bbe
    pfe -->|REST, JWT| pbe
    sfe -->|REST| sbe
    mobilna -->|QR plaćanje| bbe
    pbe <-->|init i callback| sbe
    sbe <-->|zahtev, ishod, provera| bbe
    bbe -->|samo za valute koje nisu RSD| kurs
    pbe --- pdb
    sbe --- sdb
    bbe --- bdb
```

Svaki poziv između sistema ima svoju tajnu u zaglavlju:

| Poziv | Zaglavlja |
|---|---|
| Parking → PSP (inicijalizacija transakcije) | `X-Merchant-Id`, `X-Api-Key` |
| PSP → Parking (callback sa statusom) | `X-PSP-Callback-Key` |
| PSP → Banka (zahtev i provera statusa) | `X-Acquirer-Api-Key` |
| Banka → PSP (javljanje ishoda) | `X-Acquirer-Api-Key` (isti zajednički ključ) |

Po specifikaciji računi kupaca i prodavca su u istoj banci, pa jedan servis ima obe uloge (acquirer i issuer).

## 2. Dijagram sekvenci: plaćanje karticom

Brojevi u napomenama su stavke iz specifikacije (poglavlje „Plaćanje platnom karticom“).

```mermaid
sequenceDiagram
    autonumber
    actor K as Kupac
    participant PF as Parking frontend
    participant PB as Parking backend
    participant SF as PSP frontend
    participant SB as PSP backend
    participant B as Banka

    K->>PF: zona, vozilo, trajanje
    PF->>PB: POST /api/parking-orders
    PB->>PB: izračunaj cenu, sačuvaj nalog (PENDING_PAYMENT)
    PB-->>PF: id naloga
    PF->>PB: POST /api/parking-orders/{id}/payment

    Note over PB,SB: Stavka 1: inicijalizacija transakcije
    PB->>SB: POST /api/payments/init (iznos, valuta, MERCHANT_ORDER_ID, vreme)
    SB->>SB: proveri API ključ, sačuvaj transakciju (CREATED, rok 15 min)
    SB-->>PB: transactionId, paymentUrl
    PB-->>PF: paymentUrl
    PF->>SF: preusmeravanje na /pay/{transactionId}
    SF->>SB: GET /api/public/payments/{id}
    SB-->>SF: iznos i aktivni načini plaćanja
    K->>SF: bira Card payment
    SF->>SB: POST /api/public/payments/{id}/method (CARD)

    Note over SB,B: Stavke 2 i 3: PAYMENT_ID i PAYMENT_URL
    SB->>SB: generiši STAN i PSP_TIMESTAMP (IN_PROGRESS)
    SB->>B: POST /api/acquirer/payments (MERCHANT_ID, iznos, valuta, STAN, PSP_TIMESTAMP, rok, metod)
    B->>B: proveri ključ i trgovca, preračunaj u RSD, sačuvaj zahtev
    B-->>SB: PAYMENT_ID, PAYMENT_URL
    SB-->>SF: PAYMENT_URL
    SF->>B: preusmeravanje na GET /pay/{paymentId}
    B-->>K: forma za karticu (Visa i Mastercard logo, iznos samo za čitanje)

    Note over K,B: Stavke 4 i 5: unos kartice i rezervacija sredstava
    K->>B: POST /pay/{paymentId} (PAN, MM/YY, CVV, ime)
    B->>B: zaključaj zahtev, proveri rok i formu (Luhn, datum)
    B->>B: pronađi račun po HMAC-u PAN-a, proveri datum i CVV
    B->>B: zaključaj račun, rezerviši sredstva
    B->>B: upiši ishod, GLOBAL_TRANSACTION_ID i vreme odluke
    B-->>K: 303, pa stranica sa ishodom

    Note over SB,PB: Stavka 6: ishod do PSP-a i parkinga (asinhrono)
    B->>SB: POST /api/bank/payment-status (status, STAN, GLOBAL_TRANSACTION_ID, ACQUIRER_TIMESTAMP)
    SB->>SB: proveri ključ i slaganje sa transakcijom, sačuvaj ishod
    SB-->>B: 204
    opt poruka banke nije stigla (rezerva)
        SB->>B: GET /api/acquirer/payments/{paymentId}, ista transakcija na oko 10 s
        B-->>SB: isti podaci o ishodu
    end
    SB->>PB: POST /api/parking-orders/payment-callback (SUCCESS ili FAILED)
    PB->>PB: proveri tajnu, iznos i valutu
    alt SUCCESS
        PB->>PB: nalog PAID, aktiviraj parking sesiju
    else FAILED
        PB->>PB: nalog PAYMENT_FAILED, bez sesije
    end
    PB-->>SB: 200

    K->>B: „Vrati se na parking nalog“
    B-->>K: link ka PSP-u
    K->>SB: GET /api/public/payments/{id}/parking-return
    opt ishod još nije stigao
        SB->>B: odmah proveri status
    end
    SB-->>K: 303 na SUCCESS_URL, FAILED_URL ili ERROR_URL
    K->>PF: stranica parking naloga
    PF->>PB: GET /api/parking-orders/reference/{referenca}
    PB-->>PF: status i sesija
```

Povratak kupca i javljanje parkingu su nezavisni: sesija se aktivira i ako kupac zatvori karticu pregledača.

## 3. Alternativni tokovi

| Situacija | Ko je obrađuje | Ishod |
|---|---|---|
| Neispravno popunjena forma (Luhn, format ili istekao datum, CVV, ime) | `CardForm` (i `card-form.js` u pregledaču) | forma se vraća sa porukama, pokušaj nije potrošen |
| Pogrešna kartica ili CVV, nedovoljno sredstava | `CardPayments`, `FundsReservation` | `FAILED`, bez rezervacije |
| Drugi pokušaj ili dupli klik na isti `PAYMENT_URL` | `CardPayments` (zaključan red, postojeći ishod) | vraća se prvi ishod, nema druge naplate |
| Rok od 15 minuta je prošao | banka, pa PSP | `EXPIRED`, parking dobija `FAILED` |
| PSP nije dobio odgovor banke na zahtev | `BankPaymentReconciliation` ponavlja isti zahtev | banka prepoznaje `pspTransactionId` i ne pravi drugi zahtev |
| Banka trajno odbija zahtev (422) | `BankPaymentStartService` | `ERROR`, kupac ide na `ERROR_URL` |
| Banka privremeno nedostupna | PSP | transakcija ostaje `IN_PROGRESS`, provera se ponavlja |
| PSP ne primi javljanje banke | `BankPaymentReconciliation` | PSP sam preuzme ishod pri sledećoj proveri |
| Javljanje bez ključa ili sa podacima koji se ne slažu | `BankNotificationController`, `BankPaymentReconciliation` | odbijeno (401 ili 409), transakcija se ne menja |
| Parking ne potvrdi callback | `BankPaymentReconciliation` | novi pokušaj posle 30 s |
| Isti callback stigne dva puta | `PaymentCallbackService` | isti odgovor, ne pravi se druga sesija |

Stanja transakcije u PSP-u:

```mermaid
stateDiagram-v2
    [*] --> CREATED: inicijalizacija
    CREATED --> IN_PROGRESS: izabran način plaćanja
    IN_PROGRESS --> SUCCESS: banka rezervisala sredstva
    IN_PROGRESS --> FAILED: banka odbila
    IN_PROGRESS --> EXPIRED: istekao rok
    IN_PROGRESS --> ERROR: banka ne može da primi zahtev
```

## 4. Model podataka

Svaki sistem ima svoju bazu. Veze između baza nisu strani ključevi nego identifikatori koji se prenose kroz API.

### 4.1 parking_db

```mermaid
erDiagram
    parking_users ||--o{ vehicles : ima
    parking_users ||--o{ parking_orders : pravi
    parking_zones ||--o{ parking_orders : "za zonu"
    vehicles ||--o{ parking_orders : "za vozilo"
    parking_orders ||--o| parking_sessions : "aktivira kad je placen"

    parking_users {
        bigint id PK
        varchar email UK
        varchar password_hash
        timestamptz created_at
    }
    vehicles {
        bigint id PK
        bigint owner_id FK
        varchar registration_plate "jedinstvena po vlasniku"
    }
    parking_zones {
        bigint id PK
        varchar name
        numeric hourly_rate
        varchar currency
        int min_duration_minutes
        int max_duration_minutes
    }
    parking_orders {
        bigint id PK
        uuid payment_reference UK "MERCHANT_ORDER_ID"
        bigint owner_id FK
        bigint zone_id FK
        bigint vehicle_id FK
        int duration_minutes
        bigint effective_duration_minutes
        int billable_hours
        numeric hourly_rate
        numeric total_price
        varchar currency
        varchar status "PENDING_PAYMENT, PAID, PAYMENT_FAILED"
        varchar psp_transaction_id
        timestamptz created_at
    }
    parking_sessions {
        bigint id PK
        bigint order_id FK, UK
        bigint owner_id FK
        bigint zone_id FK
        bigint vehicle_id FK
        timestamptz starts_at
        timestamptz expires_at
        numeric paid_amount
        varchar currency
        varchar psp_transaction_id
    }
```

`parking_sessions` takođe ima veze ka korisniku, zoni i vozilu; na dijagramu su izostavljene radi preglednosti.

### 4.2 psp_db

```mermaid
erDiagram
    users ||--o| clients : "prijava klijenta"
    clients ||--o{ client_payment_methods : pretplata
    payment_methods ||--o{ client_payment_methods : nacin
    clients ||--o{ transactions : inicira
    payment_methods |o--o{ transactions : izabran

    users {
        uuid id PK
        varchar username UK
        varchar password_hash "BCrypt"
        varchar role "SUPER_ADMIN, CLIENT"
        boolean must_change_password
        boolean mfa_enabled
        varchar mfa_secret_encrypted
        int failed_login_attempts
        timestamptz locked_until
        timestamptz created_at
    }
    clients {
        uuid id PK
        uuid user_id FK, UK
        varchar name
        varchar merchant_id UK
        varchar api_key_hash
        varchar callback_secret_encrypted
        varchar success_url
        varchar failed_url
        varchar error_url
        varchar notification_url
        boolean active
        timestamptz created_at
        bigint version
    }
    payment_methods {
        uuid id PK
        varchar code UK "CARD, QR, PAYPAL, CRYPTO"
        varchar name
        boolean active
    }
    client_payment_methods {
        uuid id PK
        uuid client_id FK
        uuid payment_method_id FK
        boolean active
        text config_encrypted
        bigint version
    }
    transactions {
        uuid id PK
        uuid client_id FK
        varchar merchant_order_id "jedinstven po klijentu"
        timestamptz merchant_timestamp
        numeric amount
        varchar currency
        varchar status
        uuid payment_method_id FK
        timestamptz created_at
        timestamptz expires_at
        varchar bank_merchant_id
        varchar bank_stan "STAN"
        timestamptz bank_psp_timestamp "PSP_TIMESTAMP"
        uuid bank_payment_id "PAYMENT_ID"
        varchar bank_payment_url "PAYMENT_URL"
        numeric bank_amount_rsd
        uuid bank_global_transaction_id "GLOBAL_TRANSACTION_ID"
        timestamptz bank_result_at "ACQUIRER_TIMESTAMP"
        timestamptz bank_poll_after
        timestamptz callback_after
        timestamptz callback_delivered_at
        bigint version
    }
    audit_logs {
        uuid id PK
        timestamptz timestamp
        varchar actor
        varchar action
        varchar target
        varchar ip_address
        boolean success
        varchar details
    }
```

### 4.3 bank_db

```mermaid
erDiagram
    bank_accounts ||--o{ payment_cards : ima
    acquirer_payments ||--o| payment_results : "najvise jedan ishod"
    bank_accounts |o--o{ payment_results : "sa racuna"
    bank_accounts ||--o{ mobile_bank_sessions : "prijava (QR)"

    bank_accounts {
        uuid id PK
        varchar username UK
        varchar password_hash
        numeric available_rsd "ne moze ispod nule"
    }
    payment_cards {
        uuid id PK
        uuid account_id FK
        char pan_hmac UK
        char pan_last4
        char expiry "MM/YY"
    }
    acquirer_payments {
        uuid id PK "PAYMENT_ID"
        uuid psp_transaction_id UK
        varchar merchant_id
        varchar stan
        timestamptz psp_timestamp
        numeric amount
        varchar currency
        timestamptz expires_at
        varchar payment_method "CARD, QR"
        text qr_content "samo za QR"
        numeric amount_rsd
        numeric exchange_rate
        varchar exchange_source
        timestamptz exchange_published_at
    }
    payment_results {
        uuid payment_id PK, FK
        uuid account_id FK "prazan kad kartica nije prepoznata"
        uuid global_transaction_id UK
        varchar result "SUCCESS, FAILED"
        timestamptz decided_at "ACQUIRER_TIMESTAMP"
        numeric amount_rsd
    }
    mobile_bank_sessions {
        char token_hash PK
        uuid account_id FK
        timestamptz expires_at
    }
    qr_reference_counters {
        varchar terminal_id PK
        date reference_date PK
        int last_number
    }
```

U `acquirer_payments` je jedinstvena i kombinacija `merchant_id`, `stan`, `psp_timestamp`.

### 4.4 Veze između baza

| Podatak | parking_db | psp_db | bank_db |
|---|---|---|---|
| MERCHANT_ORDER_ID | `parking_orders.payment_reference` | `transactions.merchant_order_id` | |
| ID PSP transakcije | `parking_orders.psp_transaction_id`, `parking_sessions.psp_transaction_id` | `transactions.id` | `acquirer_payments.psp_transaction_id` |
| PAYMENT_ID | | `transactions.bank_payment_id` | `acquirer_payments.id` |
| STAN i PSP_TIMESTAMP | | `transactions.bank_stan`, `bank_psp_timestamp` | `acquirer_payments.stan`, `psp_timestamp` |
| GLOBAL_TRANSACTION_ID | | `transactions.bank_global_transaction_id` | `payment_results.global_transaction_id` |

## 5. Odluke koje treba obrazložiti

- **Banka javlja ishod, a PSP ga po potrebi sam proveri (stavka 6).** Čim upiše odluku, banka je šalje PSP-u, jednom i bez ponavljanja. Ako se poruka izgubi, PSP isti podatak preuzme periodičnom proverom, pa banci ne treba sopstveni red za ponovno slanje. Provera pokriva i istek roka (specijalni slučajevi 2 i 5).
- **Podaci o kartici (PCI DSS, zahtev 3).** PAN se ne čuva: banka pamti samo njegov HMAC i poslednje četiri cifre. CVV se ne čuva nigde, nego se računa iz tajnog ključa. Forma ne vraća unete vrednosti, a podaci o kartici nikad ne prolaze kroz PSP ni parking.
- **Jedan URL, jedna transakcija, jedan pokušaj (stavka 4d).** Red zahteva se zaključava, a `payment_results.payment_id` je primarni ključ, pa baza ne dozvoljava drugi ishod.
- **Iznos se ne može izmeniti (stavka 4e).** Na formi je samo tekst; banka rezerviše iznos sačuvan u `acquirer_payments`.
- **SUCCESS, FAILED i ERROR URL.** Ne šalju se uz svaki zahtev, nego ih klijent jednom podesi u PSP portalu (specifikacija to dozvoljava).
- **Autentifikacija PSP-a kod banke (stavka 3a).** Koristi se zajednički API ključ preko HTTPS-a; specifikacija kao primere navodi sertifikat ili HMAC.

## 6. Poznata ograničenja

- Ako kupac uopšte ne izabere način plaćanja, PSP transakcija ostaje `CREATED` i posle roka, a parking nalog ostaje `PENDING_PAYMENT` (specijalni slučaj 3).
- PSP u jednom prolazu proverava najviše 5 transakcija i parkingu javlja najviše 5 ishoda, na 5 s. Za testove opterećenja (2000 kupaca) to će biti usko grlo.
