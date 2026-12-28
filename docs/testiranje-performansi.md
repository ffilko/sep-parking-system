# Testiranje performansi

## Scenario 1: 2.000 kupaca istovremeno plaća karticom

Test: [`performance/scenario1.mjs`](../performance/scenario1.mjs). Svaki kupac prolazi ceo tok: nalog, pokretanje plaćanja, stranica PSP-a, izbor kartice, forma banke i naplata. Od 2.000 kupaca, 1.800 ima svoj račun, a 200 deli jedan račun na kome ima novca za tačno 100 kupovina. Greške servera i mreže kupac ponavlja kao novi klik.

Na kraju test poredi parking, PSP i banku. Uspešan je samo ako:

- svaki nalog ima isti ishod u sva tri sistema, a sesija postoji samo za plaćen nalog,
- je sa svakog računa skinut tačan iznos, a nijedan nije otišao u minus,
- je sa zajedničkog računa prošlo tačno 100 plaćanja.

### Problemi i rešenja

| Kada nastaje problem | Endpoint ili korak | Ugrožena komponenta | Uzrok | Rešenje |
|---|---|---|---|---|
| Kad bar 10 zahteva istovremeno pokrene plaćanje. Izmereno: sa 20 kupaca nije prošao nijedan. | `POST /api/payments/init` | PSP, veze ka bazi | Zahtev drži jednu vezu i traži drugu za audit log. Deset zahteva zauzme svih 10 veza i čekaju jedni druge do isteka vremena. | Audit log se upisuje u istoj transakciji, pa zahtev koristi jednu vezu (`AuditService.log`). |
| Posle naplate, kad se nakupi mnogo potvrda | PSP → `POST /api/parking-orders/payment-callback` | PSP, isporuka potvrda parkingu | PSP šalje 5 potvrda, jednu po jednu, pa čeka 5 s. Oko 1 u sekundi. | Do 100 potvrda svake sekunde, 20 istovremeno. Ista izmena važi za proveru statusa u banci (`BankPaymentReconciliation`). |
| Kad više plaćanja ide sa istog računa | Banka, `POST /pay/{id}` | Banka, stanje na računu | Dva plaćanja bi mogla da potroše isti novac. | Zaključavanje reda računa i uslovno skidanje novca. Postojalo je i pre testa, a test ga potvrđuje (`FundsReservation`). |

### Izmereno

Laptop sa 16 logičkih procesora. Test, tri servera i baza rade na istom računaru, bez Dockera, sa jednom instancom svakog servera.

| | Pre | Posle |
|---|---|---|
| 20 kupaca | 0 od 20 stiglo do plaćanja | 20 od 20 |
| 2.000 kupaca, stiglo do kraja plaćanja | 2.000 za 60,5 s | 2.000 za 66,9 s |
| Parking potvrdio | 35 posle 91 s, za sve bi trebalo oko pola sata (procena) | svih 2.000 posle 80,5 s |
| Plaćeno / odbijeno zbog stanja | nije završeno | 1.900 / 100 |
| Razlika između tri sistema | nije završeno | 0 |

Ponovljeno u Dockeru, na istom laptopu, posle izmena: 2.000 od 2.000 stiglo do kraja plaćanja za 74,1 s, bez ponovljenih klikova. Parking je potvrdio sve posle 96,9 s. Plaćeno je 1.900, odbijeno 100, a razlika između sistema je 0.

Vreme do kraja plaćanja se nije popravilo. Samo otvaranje 2.000 HTTPS veza ka jednoj statičnoj slici traje 7–10 s, jer test i serveri dele procesor. Realnije vreme se dobija kad se test pokrene sa drugog računara.

### Pokretanje

Test upisuje kupce, račune i kartice sa oznakom `load-` u sve tri baze i ne briše ih, pa ga pokrenite nad kopijom podataka. Potreban je Node.js 24.5 ili noviji i Parking klijent u PSP-u sa uključenom karticom i računom.

```powershell
docker compose -f compose.yaml -f docker/compose.load.yaml up -d --build --wait
node --env-file=.env performance/scenario1.mjs
```

Manji broj kupaca: `$env:LOAD_BUYERS = 20` pre pokretanja.
