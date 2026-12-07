# Parking banka na Androidu

Za lokalnu demonstraciju potrebni su pokrenut bankarski backend na HTTPS portu 8445, javni sertifikat banke i Android telefon povezan USB-om. Na računaru su potrebni Android SDK, platform-tools i JDK 17. Na telefonu uključi USB debugging i potvrdi vezu s računarom.

Iz direktorija mobilne aplikacije u PowerShellu pokreni:

```powershell
npm.cmd ci
$env:ANDROID_HOME = 'C:\Android\Sdk'
$env:JAVA_HOME = 'C:\putanja\do\jdk-17'
$env:Path = "$env:ANDROID_HOME\platform-tools;$env:Path"
adb devices
adb reverse tcp:8445 tcp:8445
adb reverse tcp:8081 tcp:8081
$env:EXPO_PUBLIC_BANK_URL = 'https://localhost:8445'
$env:BANK_MOBILE_DEV_CERT = (Resolve-Path '../../.docker-tls/bank-backend.crt').Path
npx.cmd expo prebuild --platform android --no-install
npm.cmd run android
```

U `JAVA_HOME` upiši putanju do instaliranog JDK 17 i prilagodi `ANDROID_HOME` ako je SDK instaliran drugde. Telefon mora biti označen kao `device` u ispisu komande `adb devices`. USB prosleđivanje omogućava da `localhost` na telefonu dođe do banke na računaru sa postojećim lokalnim sertifikatom.

Primer koristi sertifikat Docker banke. Ako banku pokrećeš iz IntelliJ-a, podesi putanju do javnog sertifikata te instance. Ako ADB prikaže isti telefon dva puta, `adb devices -l` prikazuje oba transporta. Izaberi jedan pomoću `adb -t <transport_id> reverse tcp:8445 tcp:8445` i isto uradi za port 8081.

Za lokalni certifikat koristi se Android debug build. Expo Go ne učitava mrežnu konfiguraciju ovog projekta. Ako promijeniš bankarski certifikat, ponovo izgradi Android aplikaciju s novim javnim certifikatom. Privatni keystore ostaje na računaru.

Prijavi se kao `kupac1` ili `kupac2` lozinkom iz lokalne konfiguracije banke. Napravi novi parking nalog, otvori bankarski QR na računaru, skeniraj ga telefonom i provjeri primaoca, iznos i raspoloživa sredstva prije potvrde.
