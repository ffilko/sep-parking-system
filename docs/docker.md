# Pokretanje SEP projekta u Dockeru

Za lokalni razvoj na Windowsu potrebni su Docker Desktop u režimu Linux kontejnera, PowerShell i `keytool` iz JDK-a za izradu razvojnih sertifikata. Docker pokreće Java i Node procese i PostgreSQL 18. Android build i USB prosleđivanje pokreću se na Windowsu.

## Jednokratno podešavanje

1. Kopirajte `.env.example` u `.env` i popunite vrednosti. Ako već koristite IntelliJ Run/Debug Configurations, prepišite postojeće lozinke i ključeve. `POSTGRES_PASSWORD` je nova lokalna administratorska lozinka za Compose PostgreSQL. Putanje i adrese između servisa već su podešene u Compose-u.
2. Za novu instalaciju napravite sopstvene vrednosti za JWT, PSP enkripciju i HMAC kartica. Za svaki ključ pokrenite zasebno `[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))` u PowerShell 7. Za demonstraciju popunite i `BANK_DEMO_FIRST_PASSWORD` i `BANK_DEMO_SECOND_PASSWORD`. Za demo konfiguraciju banke terminal ima osam alfanumeričkih znakova, račun 18 cifara, šifra plaćanja tri cifre i kategorija trgovca četiri cifre. Ako je parking zona u RSD, spoljni kurs nije potreban. Za podržane strane valute unesite svoj `BANK_FX_APP_ID`.
3. Pokrenite `./docker/New-DevCertificates.ps1`. Ako zadate sopstveni `-StorePassword`, unesite istu vrednost kao `SEP_TLS_PASSWORD` u `.env`. Skripta pravi razvojne sertifikate za Compose imena servisa i za `localhost`. U pregledaču odobrite lokalne sertifikate ili dodajte javne `.docker-tls/web.crt` i `.docker-tls/bank-backend.crt` u pouzdane sertifikate za svoj lokalni profil.
4. Proverite konfiguraciju sa `docker compose config --quiet`. Ako prenosite postojeće baze, pređite na odeljak za prenos pre pokretanja aplikacija.

Svaki član tima pravi svoj `.env` i svoje razvojne sertifikate. Git deli `.env.example`. Lokalni `.env`, generisani privatni keystore fajlovi i dumpovi su ignorisani. Za vrednosti koje sadrže znak `$`, koristite jednostruke navodnike u `.env` da Compose ne obavi interpolaciju.

## Prvo pokretanje sa praznim bazama

1. Unesite privremene vrednosti za tri `PARKING_PSP_*` promenljive iz šablona i pokrenite `docker compose up -d --build --wait psp-frontend`. Otvorite PSP na portu 5174 i prijavite se kao `superadmin` sa `PSP_ADMIN_PASSWORD`. Pratite ekrane za promenu lozinke i podešavanje MFA.
2. U PSP-u kreirajte Parking klijenta. Podesite njegov **Notification URL** na `https://parking-backend:8444/api/parking-orders/payment-callback`. Unesite izdati merchant ID, API ključ i callback secret u `PARKING_PSP_MERCHANT_ID`, `PARKING_PSP_API_KEY` i `PARKING_PSP_CALLBACK_SECRET`. Prijavite se i kao Parking klijent u PSP-u i aktivirajte karticu i QR za tog klijenta.
3. Pokrenite ceo sistem sa `docker compose up -d --build --wait`. Dodajte demo zonu kada parking backend pripremi šemu. Pokrenite sledeću komandu jednom po praznoj bazi.

```powershell
docker compose exec -T db psql -U parking_app -d parking_db -v ON_ERROR_STOP=1 -c "INSERT INTO parking_zones (name, hourly_rate, currency, min_duration_minutes, max_duration_minutes) SELECT 'Demo zona', 120.00, 'RSD', 60, 180 WHERE NOT EXISTS (SELECT 1 FROM parking_zones WHERE name = 'Demo zona');"
```

## Prenos postojeće lokalne PostgreSQL baze

Sačuvajte postojeći `PSP_ENCRYPTION_KEY`, `BANK_CARD_HMAC_KEY`, JWT ključeve i podatke Parking klijenta. Prvi ključ je potreban za čitanje šifrovanih tajni u PSP bazi, a HMAC ključ za prepoznavanje postojećih kartica. Ako je izvor glavna verzija 18, koristite `pg_dump` iz PostgreSQL 18. Za drugu glavnu verziju proverite kompatibilnost i odredišnu verziju pre pokretanja ovog postupka.

1. Ostavite izvorni PostgreSQL pokrenut, zaustavite stare backende i izvezite baze. Primer koristi Windows PostgreSQL 18 na portu 5432. `-W` traži svaki password bez ispisivanja u komandnoj liniji. Na grešci zaustavite postupak pre vraćanja.
2. Pokrenite samo Compose servis `db`. Vratite kopije u nov, prazan Compose volumen pre nego što bilo koji backend pokrene migracije. Naredbe u primeru koriste `pg_restore --single-transaction` za svaku bazu.

```powershell
$pgDump = 'C:/Program Files/PostgreSQL/18/bin/pg_dump.exe'
$owners = [ordered]@{ parking_db = 'parking_app'; psp_db = 'psp_user'; bank_db = 'bank_app' }
New-Item -ItemType Directory -Force docker-backups | Out-Null
foreach ($database in $owners.Keys) {
    $archive = "docker-backups/$database.dump"
    if (Test-Path -LiteralPath $archive) { throw "Archive already exists: $archive" }
    & $pgDump -h localhost -p 5432 -U $owners[$database] -W -Fc -f $archive $database
    if ($LASTEXITCODE -ne 0) { throw "Export failed: $database" }
}

docker compose up -d --wait db
if ($LASTEXITCODE -ne 0) { throw 'Compose PostgreSQL did not start.' }
foreach ($database in $owners.Keys) {
    $archive = "/tmp/$database.dump"
    docker compose cp "docker-backups/$database.dump" "db:$archive"
    if ($LASTEXITCODE -ne 0) { throw "Copy failed: $database" }
    docker compose exec -T db pg_restore -U postgres --role $owners[$database] --no-owner --no-acl --single-transaction -d $database $archive
    if ($LASTEXITCODE -ne 0) { throw "Restore failed: $database" }
}
```

3. Uporedite brojeve korisnika, naloga i transakcija na izvoru i kopiji. Pokrenite `docker compose up -d --build --wait`. U profilu postojećeg Parking klijenta u PSP-u promenite **Notification URL** na `https://parking-backend:8444/api/parking-orders/payment-callback`. PSP zahteva da se ta adresa poklapa sa podešavanjem servisa. Proverite da sačuvani success, failed i error URL-ovi vode na dostupne stranice Parking frontenda. Sačuvajte izvor i dumpove dok ne potvrdite rad.

## Svakodnevno pokretanje i provera

| Aplikacija | Adresa sa Windowsa |
| --- | --- |
| Parking | `https://localhost:5173` |
| PSP | `https://127.0.0.1:5174` |
| Banka | `https://localhost:8445` |

Za PSP koristite adresu iz tabele. Na Windowsu drugi proces može da sluša na IPv6 adresi na istom portu, pa `localhost:5174` može da otvori taj proces.

- Pokrenite `docker compose up -d --build --wait` i proverite statuse kroz `docker compose ps`. Po potrebi pogledajte `docker compose logs parking-backend psp-backend bank-backend`.
- Za Android pratite [uputstvo aplikacije](../bank/bank-mobile/README.md). Kao `BANK_MOBILE_DEV_CERT` postavite apsolutnu putanju do `.docker-tls/bank-backend.crt`. Ako se sertifikat promeni, pokrenite Expo prebuild nakon postavljanja promenljive i ponovo izgradite Android debug aplikaciju. Adresa i USB port banke ostaju isti.
- Proverite Parking prijavu i PSP prijavu sa MFA. Prođite uspešno i odbijeno kartično plaćanje i QR skeniranje i potvrdu na telefonu. Proverite da su i rezultat u PSP-u i stanje parking naloga ispravni po povratku iz banke.
- Gasite sistem sa `docker compose down`. Ponovno pokretanje koristi isti volumen. `docker compose down -v` uklanja taj PostgreSQL volumen sa svim podacima.
