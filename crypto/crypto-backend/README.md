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
