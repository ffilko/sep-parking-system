# Crypto backend – lokalna baza

Komande se izvršavaju iz korena repozitorijuma. Potreban je Docker Desktop.
Pripremi osnovni Compose .env prema docs/docker.md. Ako ne postoji, kopiraj
crypto/crypto-backend/.env.example u crypto/crypto-backend/.env.crypto.
U oba lokalna fajla postavi isti CRYPTO_DB_PASSWORD pre pokretanja baze.
Koristi zasebnu nasumičnu lozinku i ne upisuj je u šablone.

## IntelliJ i Docker PostgreSQL

```powershell
docker compose -f compose.yaml -f docker/compose.crypto-local.yaml up -d --wait db
docker compose exec -T db psql -X -U postgres -d postgres -f /docker-entrypoint-initdb.d/20-crypto.sql
```

Prva komanda pokreće zajednički PostgreSQL i izlaže ga samo na 127.0.0.1:5435.
Na novom volumenu baza se inicijalizuje automatski. Druga komanda dodaje
crypto_db na postojećem volumenu. Bezbedno ju je ponoviti. Ne menja lozinku
postojeće uloge. Ne briši volumen radi ponovne inicijalizacije.

U IntelliJ-u osveži Maven i pokreni CryptoApplication sa JDK 25 i radnim
direktorijumom crypto/crypto-backend. Korisnik je crypto_app, a lokalni
CRYPTO_DB_URL je jdbc:postgresql://127.0.0.1:5435/crypto_db.
Provera dostupnosti je GET http://127.0.0.1:8446/actuator/health.

Za pristup iz Compose mreže adresa baze je db:5432. Običan docker compose up
bez dodatnog fajla može ponovo kreirati db kontejner bez lokalnog porta.
Ako istovremeno pokrećeš ceo sistem i lokalni Crypto backend, koristi oba
-f argumenta i pri pokretanju celog sistema.

Flyway čita src/main/resources/db/migration. Hibernate proverava šemu
pri pokretanju (validate). Poslovne tabele se dodaju verzionisanim migracijama.

## Integracioni test repozitorijuma

CryptoDatabaseTest se pokreće samo kada postoji CRYPTO_TEST_DB_URL.
Koristi zasebnu praznu PostgreSQL bazu crypto_test_db. Flyway migracije ostaju u
testnoj bazi, dok se probni podaci poništavaju na kraju transakcije.

Iz crypto/crypto-backend u PowerShell-u, uz pokrenut Docker i JDK 25:

```powershell
$env:CRYPTO_TEST_DB_PASSWORD = [guid]::NewGuid().ToString('N')
$testDb = docker run --rm -d -e "POSTGRES_PASSWORD=$env:CRYPTO_TEST_DB_PASSWORD" -e POSTGRES_DB=crypto_test_db --tmpfs /var/lib/postgresql -p 127.0.0.1::5432 postgres:18
if ($LASTEXITCODE -ne 0) { throw "PostgreSQL nije pokrenut" }
try {
    $address = docker port $testDb 5432/tcp
    $env:CRYPTO_TEST_DB_URL = "jdbc:postgresql://$address/crypto_test_db"
    .\mvnw.cmd test
} finally {
    docker stop $testDb
    Remove-Item Env:CRYPTO_TEST_DB_URL, Env:CRYPTO_TEST_DB_PASSWORD
}
```
