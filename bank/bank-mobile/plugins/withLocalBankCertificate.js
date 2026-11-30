const { withAndroidManifest, withDangerousMod } = require('expo/config-plugins');
const fs = require('node:fs');
const path = require('node:path');
const { X509Certificate } = require('node:crypto');

module.exports = function withLocalBankCertificate(config) {
  const certificatePath = process.env.BANK_MOBILE_DEV_CERT;
  if (!certificatePath) return config;

  const certificate = new X509Certificate(fs.readFileSync(certificatePath));
  config = withAndroidManifest(config, (mod) => {
    mod.modResults.manifest.application[0].$['android:networkSecurityConfig'] = '@xml/bank_network_security';
    return mod;
  });

  return withDangerousMod(config, ['android', (mod) => {
    const resources = path.join(mod.modRequest.platformProjectRoot, 'app', 'src', 'main', 'res');
    for (const directory of ['raw', 'xml']) {
      fs.mkdirSync(path.join(resources, directory), { recursive: true });
    }
    fs.writeFileSync(path.join(resources, 'raw', 'bank_local.pem'), certificate.toString());
    const networkConfig = `<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <debug-overrides>
        <trust-anchors>
            <certificates src="@raw/bank_local" />
        </trust-anchors>
    </debug-overrides>
</network-security-config>
`;
    const configName = 'bank_network_security.xml';
    fs.writeFileSync(path.join(resources, 'xml', configName), networkConfig);

    const debugXml = path.join(mod.modRequest.platformProjectRoot, 'app', 'src', 'debug', 'res', 'xml');
    fs.mkdirSync(debugXml, { recursive: true });
    fs.writeFileSync(path.join(debugXml, configName), networkConfig.replace(
      '<network-security-config>',
      `<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain>localhost</domain>
        <domain>127.0.0.1</domain>
    </domain-config>`,
    ));
    return mod;
  }]);
};
