module.exports = {
  name: 'Parking banka',
  slug: 'parking-bank-mobile',
  version: '1.0.0',
  orientation: 'portrait',
  android: { package: 'rs.ac.uns.ftn.sep.bankmobile' },
  ios: { bundleIdentifier: 'rs.ac.uns.ftn.sep.bankmobile' },
  plugins: [
    ['expo-camera', {
      cameraPermission: 'Kamera se koristi za skeniranje IPS QR koda.',
      recordAudioAndroid: false,
      barcodeScannerEnabled: true,
    }],
    './plugins/withLocalBankCertificate',
  ],
};
