# Plaćanje parkinga na Sepolia mreži

Pokrenuti iz korena projekta. Osnovni PSP klijent, callback i parking zona postavljaju se prema [Docker uputstvu](docker.md). Za Crypto se koriste postojeći Parking merchant ID i valuta RSD.

## Lokalna konfiguracija

- U korenski `.env` upisati `CRYPTO_DB_PASSWORD` i nasumični `CRYPTO_PSP_SHARED_SECRET` od najmanje 32 znaka. Compose prosleđuje isti ključ PSP-u i Crypto servisu. Ključ mora ostati isti dok postoje otvorene ponude.
- U `crypto/crypto-backend/.env.crypto` prema tamošnjem šablonu podesiti HTTPS Sepolia RPC adresu i javnu Ethereum adresu Parking novčanika. Kupac koristi svoj MetaMask nalog. Privatni ključevi ostaju u novčaniku.
- Ako baza postoji od ranije bez `crypto_db`, prvo proveriti korisnika i izvršiti `docker/init-crypto.sql` prema lokalnom podešavanju baze. Skripta u novom PostgreSQL volumenu radi pri inicijalizaciji.
- Ako nedostaje direktorijum `.docker-tls-crypto`, pokrenuti `./docker/New-DevCertificates.ps1 -CryptoOnly -Destination .docker-tls-crypto` sa istom lozinkom kao za ostale razvojne sertifikate. Za prilagođenu lozinku koristiti parametar `-StorePassword`.

## Pokretanje

```powershell
$env:COMPOSE_PARALLEL_LIMIT = '1'
docker compose -f compose.yaml -f docker/compose.crypto-local.yaml -f docker/compose.crypto.yaml up -d --build --wait
```

Dodatak `compose.crypto-local.yaml` izlaže PostgreSQL lokalno na portu 5435. Može se izostaviti ako nije potreban. Crypto dodatak uključuje inicijalizaciju nedostajuće pretplate samo za konfigurisanog Parking klijenta. Postojeću neaktivnu pretplatu vlasnik ponovo uključuje u PSP portalu. Razvojni HTTPS sertifikat za web treba prihvatiti u pregledaču za lokalne portove.

## Provera kupovine

1. U Parking aplikaciji izabrati zonu i trajanje. Na PSP stranici izabrati Cryptocurrency.
2. Na portu 5176 proveriti iznos, adresu i rok. Izabrati Customer Wallet u MetaMask-u i mrežu Ethereum Sepolia. Ostaviti dovoljno testnog ETH za mrežnu naknadu.
3. Potvrditi zahtev iz aplikacije. MetaMask dobija običan ETH transfer bez polja `data`. Aplikacija prijavljuje hash za konkretan nalog. Ako je iznos na istoj mreži za istog primaoca već rezervisan, nova ponuda se smanjuje do prvog slobodnog iznosa, najviše za 999 wei. Ručno slanje mimo aplikacije ne prijavljuje hash.
4. Posle slanja otvoriti Etherscan preko prikazanog hash-a. Ako se prekine veza, vratiti se na isti link u istom pregledaču. Sačuvani hash se ponovo šalje bez novog potpisa. Ako je transfer poslat, a hash nije sačuvan, sačuvati ga iz MetaMask aktivnosti i zatražiti proveru pre nove uplate.
5. Posle potvrda vratiti se u Parking i proveriti aktivnu sesiju. Povratak u pregledaču ne potvrđuje plaćanje. Crypto šalje HMAC-SHA256 potpisano obaveštenje preko HTTPS-a, PSP proverava potvrđeni transfer kod Crypto servisa i šalje postojeći callback Parkingu.

## Evidencija i izuzeci

Kurs se čita iz Coinbase ETH tabele, podrazumevano važi do 60 sekundi za nove ponude. Ponuda se zaključava do kraćeg roka između pet minuta i isteka PSP plaćanja. Obračun u wei se zaokružuje naviše do prvog celog wei. Naknadu mreže snosi kupac.

Veza je `crypto_transactions.payment_id → crypto_payments.id`, zatim `crypto_payments.psp_transaction_id → transactions.id` i `transactions.merchant_order_id` za Parking referencu. Uspešna uplata mora biti uključena u blok pre isteka ponude. Potvrde mogu stići kasnije. Zakasnele i delimične uplate na adresu trgovca zahtevaju ručnu proveru. Automatski povraćaj sredstava nije uključen. Izlazna obaveštenja se ponavljaju iz `outbox_events`.

Za automatizovane testove baze koristiti isključivo posebnu bazu `crypto_test_db` i promenljive `CRYPTO_TEST_DB_URL`, `CRYPTO_TEST_DB_USER` i `CRYPTO_TEST_DB_PASSWORD`. Testove novčanika pokrenuti sa `node --test test/wallet.test.js` iz Crypto frontenda.
