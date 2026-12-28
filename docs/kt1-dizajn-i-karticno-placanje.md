# KT1: dizajn sistema, dijagram sekvenci i model podataka

Dijagram arhitekture prikazuje kako PSP povezuje parking sa bankom, PayPal-om i provajderom za plaćanje kriptovalutom. Dijagrami sekvenci pokrivaju pripremu kupovine, četiri načina plaćanja, upravljanje PSP-om i postupanje nakon plaćanja.

## 1. Dizajn sistema

Parking, PSP i banka imaju odvojene baze. Podatke razmenjuju preko API-ja, bez direktnog pristupa tuđim bazama. Za lokalnu integraciju parking frontend očekuje parking API na `https://localhost:8444`. Parking backend u podrazumevanoj konfiguraciji koristi HTTP `8080`, pa se HTTPS i port `8444` podešavaju spolja. PSP i banka imaju podešene HTTPS portove `8443` i `8445`.

```mermaid
flowchart LR
    kupac([Kupac u pregledaču])
    mobilna([Mobilna aplikacija banke])

    subgraph Parking
        pfe[Parking frontend<br/>React, :5173]
        pbe[Parking backend<br/>Spring Boot<br/>HTTPS :8444 za integraciju]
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
    paypal[PayPal API]
    kripto[Provajder za kripto plaćanje]

    kupac --> pfe
    kupac --> sfe
    kupac -->|forma za karticu, QR stranica| bbe
    pfe -->|REST, JWT| pbe
    sfe -->|REST| sbe
    mobilna -->|QR plaćanje| bbe
    pbe <-->|init i callback| sbe
    sbe <-->|zahtev, ishod, provera| bbe
    bbe -->|samo za valute koje nisu RSD| kurs
    sbe <-->|kreiranje transakcije i potvrda ishoda| paypal
    sbe <-->|zahtev za uplatu i potvrda uplate| kripto
    pbe --- pdb
    sbe --- sdb
    bbe --- bdb
```

### Načini plaćanja

| Metod | Gde kupac potvrđuje plaćanje | Kako PSP dobija ishod |
|---|---|---|
| Platna kartica (`CARD`) | Na bankinoj stranici za unos podataka kartice. | Banka javlja ishod, a PSP može da proveri status kod banke. |
| IPS QR (`QR`) | U mobilnoj aplikaciji banke nakon skeniranja QR koda. | Banka potvrđuje ishod preko istog API-ja koji se koristi za kartično plaćanje. |
| PayPal (`PAYPAL`) | Na PayPal stranici na koju ga PSP preusmeri nakon kreiranja transakcije. | PSP preko PayPal API-ja potvrđuje da je naplata izvršena. |
| Kriptovaluta (`CRYPTO`) | U kripto novčaniku, prema instrukcijama za uplatu koje PSP dobija od provajdera. | PSP evidentira ishod kada provajder potvrdi uplatu prema pravilima za izabranu valutu i mrežu. |

PSP prikazuje metode dostupne za trgovca i prosleđuje zahtev odgovarajućem servisu. Dizajn za PayPal i kriptovalute povezuje identifikator provajdera sa PSP transakcijom, predviđa proveru autentičnosti obaveštenja i obradu ponovljenih poruka bez dupliranja ishoda. Parking za sve metode koristi isti API za inicijalizaciju i prima ishod preko callbacka. Povratak kupca u pregledaču služi za prikaz statusa naloga.

### Autentifikacija između servisa

Pozivi između parkinga, PSP-a i banke koriste sledeća zaglavlja:

| Poziv | Zaglavlja |
|---|---|
| Parking → PSP (inicijalizacija transakcije) | `X-Merchant-Id`, `X-Api-Key` |
| PSP → Parking (callback sa statusom) | `X-PSP-Callback-Key` |
| PSP → Banka (zahtev i provera statusa) | `X-Acquirer-Api-Key` |
| Banka → PSP (javljanje ishoda) | `X-Acquirer-Api-Key` (isti zajednički ključ) |

Po specifikaciji računi kupaca i prodavca su u istoj banci, pa jedan servis ima obe uloge (acquirer i issuer).

## 2. Dijagrami sekvenci

Odeljci 2.1–2.4, 2.7 i 2.8 prikazuju postojeće tokove, uz naznačene dopune pravila parkiranja. Ostali odeljci do 2.10 razrađuju PayPal, kriptovalutu, oporavak i skaliranje. Za operacije koje još nemaju implementiran API koriste se nazivi radnji.

### 2.1 Plaćanje karticom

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
    PB->>SB: POST /api/payments/init (MERCHANT_ID i API ključ u zaglavljima, iznos, valuta, MERCHANT_ORDER_ID, vreme)
    SB->>SB: proveri API ključ, sačuvaj transakciju (CREATED, rok 15 min)
    SB-->>PB: transactionId, paymentUrl
    PB-->>PF: paymentUrl
    PF->>SF: preusmeravanje na /pay/{transactionId}
    SF->>SB: GET /api/public/payments/{id}
    SB-->>SF: iznos i aktivni načini plaćanja
    K->>SF: bira Card payment
    SF->>SB: POST /api/public/payments/{id}/method (CARD)

    Note over SB,B: Stavke 2 i 3: PAYMENT_ID i PAYMENT_URL
    SB->>SB: generiši STAN i PSP_TIMESTAMP, sačuvaj račun primaoca iz profila (IN_PROGRESS)
    SB->>B: POST /api/acquirer/payments (MERCHANT_ID, iznos, valuta, STAN, PSP_TIMESTAMP, rok, metod, recipientAccount)
    B->>B: proveri ključ i trgovca, odredi iznos u RSD, sačuvaj zahtev i račun primaoca
    B-->>SB: PAYMENT_ID, PAYMENT_URL
    SB-->>SF: PAYMENT_URL
    SF->>B: preusmeravanje na GET /pay/{paymentId}
    B-->>K: forma za karticu (Visa i Mastercard logo, iznos samo za čitanje)

    Note over K,B: Stavke 4 i 5: unos kartice i rezervacija sredstava
    K->>B: POST /pay/{paymentId} (PAN, MM/YY, CVV, ime)
    B->>B: zaključaj zahtev, proveri rok i formu (Luhn, datum)
    B->>B: pronađi račun po HMAC-u PAN-a, proveri datum i CVV
    B->>B: zaključaj račun, pri uspehu rezerviši sredstva i evidentiraj priliv primaocu
    B->>B: upiši ishod, GLOBAL_TRANSACTION_ID i vreme odluke
    B-->>K: 303 na /pay/{paymentId}, za donetu odluku banka ne prikazuje stranicu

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

    K->>B: GET /pay/{paymentId}
    B-->>K: stranica koja odmah preusmerava na PSP (PSP_TRANSACTION_ID iz zahteva iz stavke 2)
    K->>SB: GET /api/public/payments/{id}/parking-return
    opt ishod još nije stigao
        SB->>B: odmah proveri status
    end
    SB-->>K: 303 na podešeni URL za ishod ili podrazumevanu adresu naloga
    K->>PF: stranica parking naloga
    PF->>PB: GET /api/parking-orders/reference/{referenca}
    PB-->>PF: status i sesija
```

Povratak kupca i javljanje parkingu su nezavisni. Sesija se aktivira i ako kupac zatvori karticu pregledača, pod uslovom da parking primi i prihvati callback. Klijentov `Notification URL` mora tačno da odgovara HTTPS adresi `PSP_PARKING_CALLBACK_URL`, a PSP i parking koriste istu callback tajnu. Direktno javljanje banke uključuje se podešavanjem `BANK_PSP_NOTIFICATION_URL`. Periodična provera PSP-a ostaje dostupna ako javljanje nije uključeno ili poruka ne stigne.


### 2.2 Priprema kupovine i pregled parkiranja

Postojeći tok obuhvata registraciju, prijavu, vozila, zone i cenu, kao i prikaz aktivnih i prethodnih sesija. Parking backend ponovo računa cenu pri kreiranju naloga. PSP dobija iznos sačuvan u nalogu.

```mermaid
sequenceDiagram
    actor K as Kupac
    participant F as Parking frontend
    participant P as Parking backend

    opt Novi korisnik
        K->>F: Unosi podatke za registraciju
        F->>P: POST /api/auth/register
        P->>P: Proveri podatke i sačuvaj heš lozinke
    end
    F->>P: POST /api/auth/login
    P-->>F: JWT nakon uspešne prijave
    F->>P: GET /api/parking-zones
    F->>P: GET /api/vehicles
    opt Novo vozilo
        F->>P: POST /api/vehicles
        P->>P: Sačuvaj tablicu za prijavljenog vlasnika
    end
    F->>P: GET /api/parking-zones/{zoneId}/price
    P-->>F: Cena za izabrano trajanje
    alt Trajanje i vozilo su validni
        F->>P: POST /api/parking-orders
        P-->>F: Nalog i iznos za plaćanje
        Note over F,P: Izbor metoda i aktivacija po potvrdi prate tokove 2.1 i 2.4–2.6
    else Izbor krši pravila ili je vozilo nedostupno
        P-->>F: Odbij zahtev i prikaži razlog
    end
    F->>P: GET /api/parking-sessions/active ili /history
    P-->>F: Sesije korisnika i podaci o plaćanju
```

Kod proverava minimalno i maksimalno trajanje i broj produženja. Dodatna pravila iz specifikacije, kao što su satnica naplate i vremenske tarife, primenjuju se pri obračunu i ponovo pre kreiranja naloga. Ako se cena promenila između prikaza i potvrde, kupac dobija novi obračun na potvrdu pre inicijalizacije. Nakon kreiranja naloga cena i valuta su fiksirane.

### 2.3 PSP portal, pristup i metode plaćanja

```mermaid
sequenceDiagram
    actor A as Super admin
    actor T as Klijent PSP-a
    participant U as PSP portal
    participant S as PSP backend

    Note over U,S: Portal koristi /api/auth/login, promenu lozinke i TOTP
    A->>U: Prijava i potvrda TOTP koda
    U->>S: POST /api/admin/clients
    S->>S: Proveri ulogu, kreiraj klijenta i evidentiraj događaj
    S-->>U: Merchant ID, API ključ, privremena lozinka i callback tajna
    T->>U: Prijava privremenom lozinkom
    U->>S: POST /api/auth/change-password
    opt Potrebno TOTP podešavanje
        U->>S: POST /api/auth/mfa/setup
        S-->>U: QR za Authenticator aplikaciju
        U->>S: POST /api/auth/mfa/enable sa TOTP kodom
    end
    U->>S: GET /api/client/payment-methods
    T->>U: Dodavanje ili promena statusa metode
    U->>S: POST /api/client/payment-methods ili PATCH /api/client/payment-methods/{code}/active
    alt Ostaje najmanje jedna aktivna metoda pri deaktivaciji
        S->>S: Sačuvaj promenu i evidentiraj je
    else Pokušaj deaktivacije poslednje aktivne metode
        S-->>U: Odbij deaktivaciju
    end
    opt Upravljanje klijentom i katalogom
        A->>U: Pregled audita, promena statusa ili rotacija kredencijala
        U->>S: Administratorski API
        S->>S: Proveri ovlašćenje i zabeleži promenu
    end
```

Klijent može da ažurira svoj profil i URL-ove kroz `/api/client/me`. API ključevi i callback tajne služe različitim smerovima komunikacije. Portal ograničava funkcije prema ulozi, obaveznoj promeni lozinke i MFA. Audit beleži identitet i akciju, bez kartičnih podataka, tokena i tajni.

### 2.4 IPS QR i mobilna banka

```mermaid
sequenceDiagram
    actor K as Kupac u pregledaču
    participant S as PSP
    participant B as Banka
    participant M as Mobilna banka
    participant P as Parking backend

    K->>S: Izaberi QR na PSP stranici
    S->>S: Sačuvaj metodu QR i račun primaoca iz profila trgovca
    S->>B: POST /api/acquirer/payments sa metodom QR i recipientAccount
    B->>B: Odredi iznos u RSD i sačuvaj zahtev i IPS sadržaj s računom primaoca
    B-->>S: PAYMENT_ID i PAYMENT_URL
    S-->>K: Preusmeri na bankinu QR stranicu
    K->>B: GET /pay/{paymentId}
    B-->>K: IPS QR kod i iznos
    K->>M: Prijava i skeniranje
    M->>B: POST /api/mobile/auth/login
    B-->>M: Token bankarske sesije
    M->>B: POST /api/mobile/qr/resolve sa tokenom i očitanim sadržajem
    B->>B: Validiraj IPS sadržaj i pronađi odgovarajući važeći zahtev
    B-->>M: Podaci zahteva i iznos za potvrdu
    K->>M: Potvrdi uplatu
    M->>B: POST /api/mobile/payments/{id}/confirm sa tokenom i QR sadržajem
    B->>B: Zaključaj zahtev i proveri sadržaj, prethodni ishod i rok
    alt Odobreno plaćanje
        B->>B: Umanji raspoloživi saldo kupca, evidentiraj priliv primaoca i upiši SUCCESS
    else Nedovoljno sredstava
        B->>B: Upiši FAILED bez promene salda ili priliva
    end
    B-->>M: Sačuvani ishod
    par Dostava ishoda parkingu
        opt Direktno javljanje je podešeno
            B->>S: POST /api/bank/payment-status posle upisa odluke
        end
        opt PSP još nema konačan ishod
            S->>B: Periodična provera statusa
            B-->>S: Status zahteva
        end
        S->>S: Proveri i sačuvaj konačan ishod
        S->>P: Callback sa ishodom
        P->>P: Ažuriraj nalog, aktiviraj sesiju samo za SUCCESS
    and Povratak dok je QR stranica otvorena
        K->>B: Periodično proveri GET /pay/{paymentId}/qr-status
        B-->>K: Konačan status
        K->>B: Ponovo učitaj GET /pay/{paymentId}
        B-->>K: Automatski povratak preko PSP-a
        K->>S: GET /api/public/payments/{id}/parking-return
        S-->>K: Preusmeri na podešenu adresu prema ishodu ili na parking nalog
    end
```

Dinarski iznos, izvor kursa i račun primaoca vezuju se za zahtev. Za već dinarski iznos nema spoljne konverzije. Promena računa u PSP profilu važi za nova plaćanja, dok započeti zahtev zadržava prethodno sačuvani račun.

Izmenjeni ili neprepoznati QR sadržaj banka odbija. Isti kupac pri ponovljenoj potvrdi dobija sačuvani ishod bez dodatnog knjiženja. Banka ponovo proverava rok nakon zaključavanja računa kupca, a PSP može primiti odluku donesenu pre isteka i nakon isteka roka. Kad banka prijavi `EXPIRED`, PSP šalje parkingu `FAILED`. Povratak pregledača i dostava callbacka odvijaju se nezavisno, pa parking nalog može privremeno prikazati da čeka potvrdu.

### 2.5 PayPal

Dizajn koristi PayPal sandbox i nalog prodavca vezan za klijenta PSP-a. Iznos i valuta dolaze iz PSP transakcije.

```mermaid
sequenceDiagram
    actor K as Kupac
    participant S as PSP
    participant Y as PayPal sandbox
    participant P as Parking backend

    K->>S: Izaberi PayPal
    S->>S: Sačuvaj pokušaj vezan za PSP transakciju
    S->>Y: Kreiraj nalog za naplatu sa istim ključem pri ponavljanju
    Y-->>S: PayPal ID i URL za odobravanje
    S-->>K: Preusmeri na PayPal
    K->>Y: Prijava i odobri ili otkaži
    alt Kupac odobri
        Y-->>K: Povratak na PSP
        K->>S: Povratak sa referencom
        S->>Y: Proveri nalog i izvrši naplatu jednom
        Y-->>S: Status i referenca naplate
        opt Obaveštenje stigne naknadno ili se odgovor izgubi
            Y->>S: Potpisano obaveštenje
            S->>Y: Nezavisno proveri status naloga i naplate
        end
    else Otkazivanje ili zatvoren pregledač
        S->>Y: Proveri stanje pre konačnog zatvaranja pokušaja
    end
    S->>S: Proveri nalog, primaoca, iznos i valutu
    alt Naplata potvrđena
        S->>P: SUCCESS callback sa PSP ID-jem
        P->>P: Evidentiraj plaćanje i primeni nalog jednom
    else Konačan neuspeh, otkaz ili istek bez naplate
        S->>P: FAILED callback
    end
```

Za odobren nalog PSP može da dovrši naplatu i bez povratka pregledača, na osnovu verifikovanog događaja ili periodične provere. Ako ishod naplate još nije poznat, ponavljanje koristi istu referencu pokušaja. Parking čuva PSP ID, a PSP čuva i PayPal reference naloga i naplate.

### 2.6 Kriptovaluta

Dizajn koristi testnu mrežu i prijemnu adresu vezanu za trgovca i pojedinačni zahtev. Provajder daje kurs pri kreiranju zahteva, a PSP čuva ponuđeni iznos, imovinu, mrežu i rok.

```mermaid
sequenceDiagram
    actor K as Kupac
    participant W as Novčanik kupca
    participant S as PSP
    participant C as Kripto provajder i testna mreža
    participant P as Parking backend

    K->>S: Izaberi kriptovalutu i mrežu
    S->>C: Kreiraj zahtev za fiksni fiat iznos
    C-->>S: ID zahteva, adresa, kripto iznos i rok
    S-->>K: Prikaži instrukcije za uplatu
    K->>W: Potvrdi slanje
    W->>C: Pošalji uplatu na zadatoj mreži
    loop Dok ishod nije poznat
        C-->>S: Potpisano obaveštenje o uplati
        S->>C: Proveri status, adresu, iznos, identifikator i potvrde
    end
    alt Pun iznos uplaćen u roku i dovoljan broj potvrda
        S->>S: Sačuvaj identifikator transakcije na mreži i potvrdi ishod jednom
        S->>P: SUCCESS callback sa originalnim fiat iznosom
    else Delimična ili zakasnela uplata
        S->>S: Evidentiraj primljeni iznos i pokreni razrešenje ili povraćaj
        S->>P: FAILED kada je potvrđeno da kupovina neće biti izvršena
    else Rok je prošao bez uplate
        S->>P: FAILED callback
    end
```

Uplata primljena u roku može sačekati potreban broj potvrda i posle roka. Delimična uplata, pogrešna mreža ili premalo potvrda ne aktiviraju sesiju. Sumnjive ili nepripisive uplate idu na ručnu proveru; povraćaj se radi kroz isti kripto kanal kada je utvrđeno kome sredstva pripadaju.

### 2.7 Produženje, istek i refundacija

Produženje je novi nalog povezan sa postojećom sesijom (`extended_session_id`), koji čuva i prvobitno vreme isteka. Po sesiji postoji najviše jedan nalog za produženje koji čeka plaćanje. To obezbeđuje zaključavanje reda sesije: drugi paralelni zahtev čeka, pa vidi nalog koji je prvi napravio. Isti zahtev vraća isti nalog, a drugo trajanje se odbija.

```mermaid
sequenceDiagram
    actor K as Kupac
    participant P as Parking backend
    participant S as PSP
    participant B as Banka

    K->>P: POST /api/parking-sessions/{id}/extensions
    P->>P: Zaključaj sesiju, proveri pravila zone i obračunaj cenu
    alt Sesija je istekla, pravila ne dozvoljavaju ili čeka drugo trajanje
        P-->>K: 400 ili 409
    else Produženje je dozvoljeno
        P->>P: Sačuvaj nalog i prethodni rok
        P-->>K: Nalog za produženje
        K->>P: POST /api/parking-orders/{id}/payment
        P->>S: Inicijalizuj novu transakciju
        K->>S: Plati izabranom metodom
        S->>B: Obradi uplatu
        B-->>S: Konačan status i vreme odluke
        S->>P: Callback sa referencom naloga i decidedAt
        P->>P: Zaključaj nalog, pa sesiju
        alt Plaćeno pre starog roka i produženje još ima smisla
            P->>P: Nalog PAID, novi rok = stari rok + trajanje
        else Plaćeno, ali se ne može primeniti
            P->>P: Nalog REFUND_PENDING, rok sesije ostaje isti
            P-->>S: 200
            loop Dok PSP ne potvrdi povraćaj
                P->>S: POST /api/payments/refund
                S->>B: POST /api/acquirer/payments/{id}/refund
                B->>B: Vrati novac samo ako već nije vraćen
                B-->>S: Vreme povraćaja
                S-->>P: Vreme povraćaja
            end
            P->>P: Nalog REFUNDED
        else Neuspeh, otkaz ili istek bez naplate
            P->>P: Nalog PAYMENT_FAILED, rok sesije ostaje isti
        end
    end
```

Merodavno je vreme odluke kod servisa plaćanja (`decidedAt`), a ne vreme kad je potvrda stigla. Zakasnela potvrda se primenjuje kada je plaćeno pre starog roka, novi rok je još u budućnosti i vozilo nema kasniju sesiju. Rok se računa od starog roka. U svim ostalim slučajevima parking vraća novac istim metodom.

Stanja parking naloga:

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT: nalog napravljen
    PENDING_PAYMENT --> PAID: plaćeno i primenjeno
    PENDING_PAYMENT --> PAYMENT_FAILED: nije plaćeno
    PENDING_PAYMENT --> REFUND_PENDING: plaćeno, ali produženje ne može da se primeni
    REFUND_PENDING --> REFUNDED: PSP potvrdio povraćaj
```

Svaka promena statusa upisuje se u `parking_order_status_changes`, sa vremenom promene i vremenom odluke.

Povraćaj je uvek u punom iznosu i sme da se ponavlja. Parking pre svakog poziva upisuje termin sledećeg pokušaja (30 s). PSP pamti povraćaj odvojeno od statusa naplate (`transactions.refunded_at`). Banka menja stanje samo ako je `payment_results.refunded_at` prazan, a na ponovljen zahtev vraća staro vreme. Povraćaj radi za karticu i QR. Za druge metode PSP odgovara sa 422, a nalog ostaje `REFUND_PENDING` dok se metod ne doda u `RefundService`.

Prva kupovina nema povraćaj zbog kašnjenja, jer sesija počinje kad parking primi potvrdu. Zakasnela potvrda pomera početak, pa kupac dobija celo plaćeno vreme.

### 2.8 Obaveštenja o isteku parkinga

```mermaid
sequenceDiagram
    participant F as Parking frontend
    participant P as Parking backend

    loop Na svakih 15 s dok je kupac prijavljen
        F->>P: GET /api/parking-orders/expiring
        P->>P: Nađi sesije kupca koje ističu za najviše 5 minuta
        P-->>F: Vozilo, zona, rok i dozvoljena produženja
        alt Ima takvih sesija
            F->>F: Prikaži poruku i link ako je produženje dozvoljeno
        else Nema ih ili je sesija produžena
            F->>F: Ukloni poruku
        end
    end
```

Termin obaveštenja se ne čuva, nego se uvek računa iz trenutnog roka sesije. Zato ga produženje samo pomera, a zastarela ili dupla poruka ne može da nastane. Poruka se vidi dok je aplikacija otvorena. Za imejl ili push bio bi potreban radnik koji šalje poruke i pamti šta je poslao, sa sesijom i rokom kao ključem.

### 2.9 Oporavak i usklađivanje statusa

Kod za bankarsko plaćanje koristi periodičnu proveru PSP-a i ponavljanje callbacka parkingu. Dizajn ispod dodaje periodično usklađivanje iz parkinga, trajniju isporuku i izolaciju sporih klijenata.

```mermaid
sequenceDiagram
    participant P as Parking backend
    participant S as PSP
    participant I as Banka ili provajder
    participant R as Radnik za isporuku

    P->>S: Inicijalizuj nalog sa MERCHANT_ORDER_ID
    S->>S: Ponovljen isti nalog vraća istu transakciju
    S->>I: Pokreni pokušaj sa stabilnim identifikatorom
    alt Odgovor ili obaveštenje je izgubljeno
        S->>I: Proveri status ili ponovi isti zahtev
        I-->>S: Postojeći rezultat
    else Ishod je stigao
        I-->>S: Verifikovan status
    end
    S->>S: Atomski upiši konačan status i zadatak isporuke
    par Dostava parkingu
        R->>P: Callback sa ograničenim vremenom čekanja
        alt Parking nije potvrdio prijem
            R->>R: Sačuvaj naredni pokušaj, oslobodi radnika
        else Callback je prihvaćen
            R->>S: Obeleži isporuku
        end
    and Nezavisna provera iz parkinga
        P->>S: Autentifikovana provera statusa svog naloga
        S-->>P: Iznos, valuta, stanje i identifikatori
    end
    P->>P: Primeni isti ishod jednom, bez obzira na izvor
```

Nedostupnost servisa ostavlja ishod nepoznat dok se ne potvrdi. Zatvaranje pregledača ne prekida obradu započetog pokušaja. Za nalog bez izabranog metoda dizajn dodaje pozadinsko zatvaranje po isteku; postojeće ograničenje opisano je u odeljku 6. Ponovljen zahtev sa istom referencom i drugim iznosom ili valutom odbija se.

### 2.10 Dostupnost, skaliranje i provere pod opterećenjem

Ciljna topologija koristi najmanje dva računara ili cloud. PSP i banka imaju više instanci iza raspodeljivača zahteva, uz trajne baze i radnike koji preuzimaju dospele zadatke uslovnom izmenom ili zakupom sa rokom. Novi klijent se uključuje kroz konfiguraciju i portal. Metodi plaćanja imaju isti interfejs za pokretanje, proveru i refundaciju, a njihove nove verzije uvode se postepeno kroz instance PSP-a, uz zadržavanje dostupnosti postojećih metoda. HTTPS, ograničavanje pristupa po ulozi, zaštita tajni i audit prate tokove 2.1 i 2.3. Sam opis ovih kontrola ne predstavlja dokaz PCI DSS usklađenosti.

```mermaid
sequenceDiagram
    participant T as Test opterećenja
    participant L as Raspodeljivač zahteva
    participant S as Aktivna instanca PSP-a
    participant D as Trajno stanje PSP-a
    participant B as Aktivna instanca banke
    participant P as Klijenti PSP-a

    T->>L: Pokreni kupovine dva klijenta i ubrizgaj otkaz
    L->>S: Preusmeri sledeći zahtev na zdravu instancu
    S->>D: Obnovi pokušaj i preuzmi dospele zadatke
    S->>B: Proveri status ili ponovi zahtev sa istim ID-jem
    B-->>S: Isti rezultat sa trajnog stanja banke
    S->>D: Sačuvaj ishod i termin isporuke
    par Spori callback klijenta A
        S->>P: Ograničen zahtev za klijenta A
        S->>D: Zakaži ponovni pokušaj po isteku vremena
    and Obrada klijenta B
        S->>P: Nastavi nezavisnu isporuku klijentu B
    end
    T->>D: Uskladi sve identifikatore i potvrde
    T->>B: Proveri ishode i rezervacije
```

Izmereni rezultati i tabela uskih grla su u dokumentu [Testiranje performansi](testiranje-performansi.md).

## 3. Alternativni tokovi

| Situacija | Ko je obrađuje | Ishod |
|---|---|---|
| Neispravno popunjena forma (Luhn, format ili istekao datum, CVV, ime) | `CardForm` (i `card-form.js` u pregledaču) | forma se vraća sa porukama, pokušaj nije potrošen |
| Pogrešna kartica ili CVV, nedovoljno sredstava | `CardPayments`, `FundsReservation` | `FAILED`, bez rezervacije |
| Drugi pokušaj ili dupli klik na isti `PAYMENT_URL` | `CardPayments` (zaključan red, postojeći ishod) | vraća se prvi ishod, nema druge naplate |
| Rok od 15 minuta je prošao | banka, pa PSP | `EXPIRED`, parking dobija `FAILED` |
| PSP nije dobio odgovor banke na zahtev | `BankPaymentReconciliation` ponavlja isti zahtev | banka prepoznaje `pspTransactionId` i ne pravi drugi zahtev |
| Banka trajno odbija zahtev (422) | `BankPaymentStartService` | `ERROR`, kupac ide na podešeni `ERROR_URL` ili podrazumevanu adresu naloga |
| Banka privremeno nedostupna | PSP | transakcija ostaje `IN_PROGRESS`, provera se ponavlja |
| PSP ne primi javljanje banke | `BankPaymentReconciliation` | PSP sam preuzme ishod pri sledećoj proveri |
| Javljanje bez ključa ili sa podacima koji se ne slažu | `BankNotificationController`, `BankPaymentReconciliation` | odbijeno (401 ili 409), transakcija se ne menja |
| Parking ne potvrdi callback | `BankPaymentReconciliation` | novi pokušaj posle 30 s |
| Isti callback stigne dva puta | `PaymentCallbackService` | isti odgovor, ne pravi se druga sesija i ne produžava se dvaput |
| Dva paralelna zahteva za produženje iste sesije | `ParkingExtensionService` (zaključana sesija) | oba dobijaju isti nalog |
| Sesija istekne tokom plaćanja produženja | `PaymentCallbackService.canStillExtend` | odlučuje vreme plaćanja: produženje ili povraćaj |
| Odgovor na zahtev za povraćaj se izgubi | `ParkingRefunds`, `RefundService`, `PaymentRefunds` | zahtev se ponavlja, novac se vraća jednom |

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
    parking_sessions |o--o{ parking_orders : "produzenja sesije"
    parking_orders ||--o{ parking_order_status_changes : "istorija statusa"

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
        int max_extensions "0 = zabranjeno"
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
        varchar status "PENDING_PAYMENT, PAID, PAYMENT_FAILED, REFUND_PENDING, REFUNDED"
        varchar psp_transaction_id
        timestamptz created_at
        bigint extended_session_id FK "samo za produzenje"
        timestamptz previous_expires_at "rok pre produzenja"
        timestamptz refund_after "sledeci pokusaj povracaja"
    }
    parking_order_status_changes {
        bigint order_id PK, FK
        int position PK
        varchar status
        timestamptz changed_at
        timestamptz decided_at "vreme placanja ili povracaja"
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
    transactions ||--o{ provider_payments : "pokušaji plaćanja"
    provider_payments ||--o| crypto_payment_details : "detalji kripto uplate"
    provider_payments ||--o{ provider_payment_events : "obaveštenja provajdera"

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
        varchar bank_account "račun primaoca iz profila"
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
        varchar bank_recipient_account "račun sačuvan pri pokretanju plaćanja"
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
        timestamptz crypto_mined_at "vreme bloka"
        timestamptz refunded_at "prazan dok novac nije vracen"
        bigint version
    }
    provider_payments {
        uuid id PK
        uuid transaction_id FK
        varchar provider "npr. PAYPAL"
        varchar provider_payment_id "jedinstven po provajderu"
        varchar status
        numeric expected_amount
        varchar asset_code "valuta ili kripto imovina"
        timestamptz created_at
        timestamptz expires_at
    }
    crypto_payment_details {
        uuid provider_payment_id PK, FK "interni ID pokušaja"
        varchar network
        varchar payment_address
        numeric received_amount
        int confirmations
    }
    provider_payment_events {
        uuid id PK
        uuid provider_payment_id FK "interni ID pokušaja"
        varchar provider
        varchar provider_event_id "jedinstven po provajderu"
        varchar event_type
        timestamptz received_at
        timestamptz processed_at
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

U `client_payment_methods` jedinstvena je kombinacija `client_id`, `payment_method_id`.

U dizajnu integracija sa spoljnim provajderima, `provider_payments` čuva svaki pokušaj plaćanja za jednu PSP transakciju. Kombinacija `(provider, provider_payment_id)` jedinstvena je kad provajder dodeli identifikator. Očekivani iznos kod provajdera čuva se u `expected_amount` i izražen je u `asset_code`. PSP transakcija zadržava izvorni iznos i valutu parking naloga. Kod kriptovaluta, `crypto_payment_details` posebno beleži primljeni iznos i potvrde, tako da se delimična uplata može evidentirati pre konačnog ishoda.

U `provider_payment_events` kombinacija `(provider, provider_event_id)` jedinstvena je za primljeno obaveštenje. PSP proverava autentičnost obaveštenja, vezu sa pokušajem i iznos i valutu ili imovinu. Za kripto uplatu proverava i pravilo potvrde za odgovarajuću mrežu. Kada PSP utvrdi konačan ishod transakcije, parking dobija originalni iznos i valutu kroz postojeći callback. Ponovljeno obaveštenje ne proizvodi drugi ishod za istu transakciju.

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
        varchar recipient_account "račun primaoca za ovaj zahtev"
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
        timestamptz refunded_at "prazan dok novac nije vracen"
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
    merchant_account_balances {
        varchar account_number PK
        numeric received_rsd "priliv umanjen za povracaje"
    }
```

U `acquirer_payments` jedinstveni su kombinacija `merchant_id`, `stan`, `psp_timestamp` i popunjene vrednosti `qr_content`.

Uspešno bankarsko plaćanje u istoj transakciji baze umanjuje `bank_accounts.available_rsd` kupca, povećava `merchant_account_balances.received_rsd` za broj iz `acquirer_payments.recipient_account` i upisuje jedan red u `payment_results`. Povraćaj u jednoj transakciji radi obrnuto i popunjava `payment_results.refunded_at`. Priliv se vezuje po broju računa. Stari zahtevi nastali pre migracije V9 mogu imati prazan `recipient_account`.

Između `acquirer_payments.recipient_account` i `merchant_account_balances.account_number` postoji logička veza po broju računa. Baza tu nema strani ključ. Red za račun primaoca nastaje pri prvoj uspešnoj uplati, pa zahtev može postojati i pre prvog priliva. `qr_reference_counters` je pomoćna tabela koja čuva poslednji redni broj po terminalu i datumu. Banka taj broj koristi pri formiranju reference u QR sadržaju, bez stranog ključa prema pojedinačnom zahtevu.

### 4.4 Veze između baza

| Podatak | parking_db | psp_db | bank_db | Spoljni provajder |
|---|---|---|---|---|
| MERCHANT_ORDER_ID | `parking_orders.payment_reference` | `transactions.merchant_order_id` | | |
| ID PSP transakcije | `parking_orders.psp_transaction_id`, `parking_sessions.psp_transaction_id` | `transactions.id`, `provider_payments.transaction_id` | `acquirer_payments.psp_transaction_id` | |
| PAYMENT_ID | | `transactions.bank_payment_id` | `acquirer_payments.id` | |
| STAN i PSP_TIMESTAMP | | `transactions.bank_stan`, `bank_psp_timestamp` | `acquirer_payments.stan`, `psp_timestamp` | |
| GLOBAL_TRANSACTION_ID | | `transactions.bank_global_transaction_id` | `payment_results.global_transaction_id` | |
| Račun primaoca | | `clients.bank_account`, `transactions.bank_recipient_account` | `acquirer_payments.recipient_account`, `merchant_account_balances.account_number` | |
| ID plaćanja kod provajdera | | `provider_payments.provider`, `provider_payments.provider_payment_id` | | Identifikator koji provajder vraća pri kreiranju plaćanja |
| ID obaveštenja provajdera | | `provider_payment_events.provider`, `provider_payment_events.provider_event_id` | | Identifikator događaja koji provajder šalje PSP-u |
