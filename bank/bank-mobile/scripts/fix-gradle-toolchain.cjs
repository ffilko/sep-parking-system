const fs = require('node:fs');
const path = require('node:path');

// React Native 0.83 ships a Foojay resolver that references a field removed in Gradle 9.
const settingsPath = path.join(__dirname, '..', 'node_modules', '@react-native', 'gradle-plugin', 'settings.gradle.kts');
const settings = fs.readFileSync(settingsPath, 'utf8');
const old = 'id("org.gradle.toolchains.foojay-resolver-convention").version("0.5.0")';
const fixed = 'id("org.gradle.toolchains.foojay-resolver-convention").version("1.0.0")';

if (settings.includes(old)) {
  fs.writeFileSync(settingsPath, settings.replace(old, fixed));
}
