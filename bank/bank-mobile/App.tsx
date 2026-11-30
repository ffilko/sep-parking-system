import { useRef, useState } from 'react';
import { CameraView, useCameraPermissions } from 'expo-camera';
import { ActivityIndicator, Linking, Pressable, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import { BankError, bankApi, type PaymentResult, type Preview } from './src/bankApi';

type Screen =
  | { kind: 'home' | 'scan' }
  | { kind: 'review' | 'uncertain'; content: string; preview: Preview }
  | { kind: 'result'; result: PaymentResult };

const colors = { ink: '#142b2a', muted: '#42625e', mint: '#e9f4ef', accent: '#14594b', white: '#fff', error: '#9e302c' };
const money = (value: number) => `${value.toFixed(2).replace('.', ',')} RSD`;

function Action({ title, onPress, secondary = false, disabled = false }: {
  title: string; onPress: () => void; secondary?: boolean; disabled?: boolean;
}) {
  return (
    <Pressable accessibilityRole="button" disabled={disabled} onPress={onPress}
      style={({ pressed }) => [styles.button, secondary && styles.secondary, pressed && styles.pressed, disabled && styles.disabled]}>
      <Text style={[styles.buttonText, secondary && styles.secondaryText]}>{title}</Text>
    </Pressable>
  );
}

function MobileBank() {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState('');
  const [screen, setScreen] = useState<Screen>({ kind: 'home' });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [permission, requestPermission] = useCameraPermissions();
  const inFlight = useRef(false);

  function resetSession() {
    setToken('');
    setPassword('');
    setScreen({ kind: 'home' });
  }

  function handleError(problem: unknown, fallback: string) {
    if (problem instanceof BankError && problem.status === 401) {
      resetSession();
      setError(token ? 'Sesija je istekla. Prijavi se ponovo.' : 'Provjeri korisničko ime i lozinku.');
    } else {
      setError(fallback);
    }
  }

  async function run(task: () => Promise<void>) {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError('');
    try {
      await task();
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  async function login() {
    await run(async () => {
      try {
        const session = await bankApi.login(username.trim(), password);
        setToken(session.token);
        setPassword('');
      } catch (problem) {
        handleError(problem, 'Prijava trenutno nije dostupna. Provjeri vezu s bankom.');
      }
    });
  }

  async function scan(content: string) {
    await run(async () => {
      setScreen({ kind: 'home' });
      try {
        const preview = await bankApi.resolve(token, content);
        setScreen({ kind: 'review', preview, content });
      } catch (problem) {
        const status = problem instanceof BankError ? problem.status : 0;
        const message = status === 410 ? 'QR zahtjev je istekao.'
          : status === 409 ? 'Ovaj zahtjev je već obrađen.'
          : status === 400 || status === 404 ? 'QR kod ne odgovara zahtjevu ove banke.'
          : 'Banka trenutno nije dostupna. Pokušaj ponovo.';
        handleError(problem, message);
      }
    });
  }

  async function confirm(preview: Preview, content: string) {
    await run(async () => {
      try {
        const result = await bankApi.confirm(token, preview.paymentId, content);
        setScreen({ kind: 'result', result });
      } catch (problem) {
        if (problem instanceof BankError && [400, 401, 404, 409, 410].includes(problem.status)) {
          setScreen({ kind: 'home' });
          handleError(problem, problem.status === 410 ? 'QR zahtjev je istekao.' : 'Zahtjev se ne može potvrditi.');
          return;
        }
        setScreen({ kind: 'uncertain', preview, content });
        setError('Veza je prekinuta pri potvrdi. Provjeri status u banci.');
      }
    });
  }

  async function checkStatus(preview: Preview, content: string) {
    await run(async () => {
      try {
        const result = await bankApi.status(token, preview.paymentId);
        setScreen({ kind: 'result', result });
      } catch (problem) {
        if (problem instanceof BankError && problem.status === 404) {
          setScreen({ kind: 'review', preview, content });
          setError('Banka još nema zabilježen ishod. Možeš ponoviti potvrdu istog zahtjeva.');
          return;
        }
        handleError(problem, 'Status još nije dostupan. Pokušaj ponovo.');
      }
    });
  }

  async function logout() {
    await run(async () => {
      try {
        await bankApi.logout(token);
      } catch {
        // Clear the local session even when the device is offline.
      }
      resetSession();
    });
  }

  function goHome() {
    setError('');
    setScreen({ kind: 'home' });
  }

  return (
    <SafeAreaView style={styles.safe}>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.layout}>
        <View style={styles.header}>
          <Text style={styles.brand}>Parking banka</Text>
          {!!token && <Action title="Odjava" onPress={logout} secondary disabled={busy} />}
        </View>
        {!token && <>
          <Text style={styles.heading}>Prijava</Text>
          <Text style={styles.label}>Korisničko ime</Text>
          <TextInput style={styles.input} accessibilityLabel="Korisničko ime" autoCapitalize="none"
            autoCorrect={false} value={username} onChangeText={setUsername} editable={!busy} />
          <Text style={styles.label}>Lozinka</Text>
          <TextInput style={styles.input} accessibilityLabel="Lozinka" secureTextEntry
            value={password} onChangeText={setPassword} editable={!busy} />
          <Action title="Prijavi se" onPress={login} disabled={busy || !username.trim() || !password} />
        </>}
        {!!token && screen.kind === 'home' && <>
          <Text style={styles.heading}>QR plaćanje</Text>
          <Text style={styles.body}>Otvori kameru i skeniraj IPS kod sa parking računa.</Text>
          <Action title="Skeniraj QR kod" disabled={busy} onPress={() => {
            setError('');
            setScreen({ kind: 'scan' });
          }} />
        </>}
        {!!token && screen.kind === 'scan' && <>
          <Text style={styles.heading}>Skeniraj QR kod</Text>
          {permission?.granted ? (
            <View style={styles.camera}>
              <CameraView style={StyleSheet.absoluteFill} facing="back" barcodeScannerSettings={{ barcodeTypes: ['qr'] }}
                onBarcodeScanned={({ data }) => { void scan(data); }}
                onMountError={() => { goHome(); setError('Kamera se nije mogla otvoriti.'); }} />
              <View pointerEvents="none" style={styles.scanFrame} />
            </View>
          ) : (
            <Action title={permission?.canAskAgain === false ? 'Otvori postavke kamere' : 'Dozvoli pristup kameri'}
              disabled={!permission} onPress={() => {
                if (permission?.canAskAgain === false) void Linking.openSettings();
                else void requestPermission();
              }} />
          )}
          <Action title="Nazad" secondary onPress={goHome} />
        </>}
        {!!token && (screen.kind === 'review' || screen.kind === 'uncertain') && <>
          <Text style={styles.heading}>{screen.kind === 'review' ? 'Potvrdi uplatu' : 'Provjeri ishod'}</Text>
          <View style={styles.card}>
            <Text style={styles.label}>Primalac</Text>
            <Text style={styles.body}>{screen.preview.recipient}</Text>
            <Text style={styles.label}>Iznos za uplatu</Text>
            <Text style={styles.amount}>{money(screen.preview.amountRsd)}</Text>
            <Text style={styles.label}>Raspoloživo na računu</Text>
            <Text style={styles.body}>{money(screen.preview.availableRsd)}</Text>
            <Text style={styles.label}>Zahtjev važi do</Text>
            <Text style={styles.body}>{new Date(screen.preview.expiresAt).toLocaleTimeString()}</Text>
          </View>
          {screen.kind === 'review' ? <>
            <Action title="Potvrdi plaćanje" disabled={busy} onPress={() => confirm(screen.preview, screen.content)} />
            <Action title="Odustani" secondary disabled={busy} onPress={goHome} />
          </> : (
            <Action title="Provjeri status" disabled={busy} onPress={() => checkStatus(screen.preview, screen.content)} />
          )}
        </>}
        {!!token && screen.kind === 'result' && <>
          <Text style={styles.heading}>{screen.result.status === 'SUCCESS' ? 'Plaćanje je potvrđeno' : 'Plaćanje je odbijeno'}</Text>
          <View style={[styles.card, styles.resultCard,
            screen.result.status === 'SUCCESS' ? styles.successResult : styles.failedResult]}>
            <Text style={styles.label}>ID transakcije</Text>
            <Text selectable style={[styles.body, styles.transactionId]}>{screen.result.globalTransactionId}</Text>
          </View>
          <Action title="Završi" onPress={goHome} />
        </>}
        {busy && <ActivityIndicator color={colors.accent} accessibilityLabel="Učitavanje" />}
        {!!error && <Text accessibilityRole="alert" style={styles.error}>{error}</Text>}
      </ScrollView>
    </SafeAreaView>
  );
}

export default function App() {
  return <SafeAreaProvider><MobileBank /></SafeAreaProvider>;
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.mint },
  layout: { flexGrow: 1, width: '100%', maxWidth: 520, alignSelf: 'center', gap: 14, paddingHorizontal: 24, paddingVertical: 20 },
  header: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 },
  brand: { color: colors.accent, fontWeight: '800', fontSize: 16 },
  heading: { color: colors.ink, fontWeight: '800', fontSize: 33 },
  label: { color: colors.muted, fontWeight: '700', fontSize: 14 },
  body: { color: colors.ink, fontSize: 17, lineHeight: 24 },
  amount: { color: colors.ink, fontWeight: '800', fontSize: 30 },
  input: { backgroundColor: colors.white, borderColor: '#b3c9c4', borderWidth: 1, borderRadius: 10, padding: 14, fontSize: 17, color: colors.ink },
  button: { backgroundColor: colors.accent, alignItems: 'center', borderRadius: 10, padding: 14 },
  secondary: { backgroundColor: '#d3e6df' },
  pressed: { opacity: 0.82 },
  disabled: { opacity: 0.55 },
  buttonText: { color: colors.white, fontWeight: '700', fontSize: 16 },
  secondaryText: { color: colors.accent },
  camera: { minHeight: 310, overflow: 'hidden', borderRadius: 14, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.ink },
  scanFrame: { width: '68%', maxWidth: 220, aspectRatio: 1, borderWidth: 2, borderColor: colors.white, borderRadius: 18 },
  card: { backgroundColor: colors.white, borderRadius: 14, padding: 20, gap: 8 },
  resultCard: { borderLeftWidth: 4 },
  successResult: { borderLeftColor: colors.accent },
  failedResult: { borderLeftColor: colors.error },
  transactionId: { fontVariant: ['tabular-nums'], fontSize: 15 },
  error: { color: colors.error, fontWeight: '600', fontSize: 15 },
});
