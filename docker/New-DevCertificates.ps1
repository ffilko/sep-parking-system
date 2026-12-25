[CmdletBinding()]
param(
    [switch]$CryptoOnly,
    [string]$Destination = (Join-Path $PSScriptRoot '../.docker-tls'),
    [ValidateLength(6, 256)]
    [string]$StorePassword = 'sep-local-dev'
)

$ErrorActionPreference = 'Stop'
$destinationPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination)
if (Test-Path -LiteralPath $destinationPath) {
    throw "TLS directory already exists: $destinationPath. Move it aside to generate a new set."
}

$keytool = (Get-Command keytool -CommandType Application).Source
$stagingPath = "$destinationPath-$([guid]::NewGuid().ToString('N'))"
[void][IO.Directory]::CreateDirectory($stagingPath)
$previousPassword = $env:SEP_KEYTOOL_PASSWORD
$env:SEP_KEYTOOL_PASSWORD = $StorePassword

function Invoke-Keytool {
    & $keytool @args
    if ($LASTEXITCODE -ne 0) {
        throw "keytool failed with exit code $LASTEXITCODE."
    }
}

try {
    $names = if ($CryptoOnly) { 'crypto-backend' } else { 'parking-backend', 'psp-backend', 'bank-backend', 'web' }
    foreach ($name in $names) {
        $san = "SAN=dns:$name,dns:localhost,ip:127.0.0.1"
        $store = Join-Path $stagingPath "$name.p12"
        $certificate = Join-Path $stagingPath "$name.crt"
        $generate = @(
            '-genkeypair', '-alias', $name, '-keyalg', 'RSA', '-keysize', '2048',
            '-validity', '365', '-dname', "CN=$name", '-ext', $san, '-ext', 'EKU=serverAuth',
            '-storetype', 'PKCS12', '-keystore', $store, '-storepass:env', 'SEP_KEYTOOL_PASSWORD'
        )
        Invoke-Keytool @generate
        Invoke-Keytool -exportcert -rfc -alias $name -keystore $store '-storepass:env' SEP_KEYTOOL_PASSWORD -file $certificate

        if ($name -ne 'web') {
            $truststore = Join-Path $stagingPath 'truststore.p12'
            Invoke-Keytool -importcert -noprompt -alias $name -file $certificate -keystore $truststore -storetype PKCS12 '-storepass:env' SEP_KEYTOOL_PASSWORD
        }
    }
    [IO.Directory]::Move($stagingPath, $destinationPath)
    Write-Output "Development certificates created in $destinationPath."
}
finally {
    $env:SEP_KEYTOOL_PASSWORD = $previousPassword
    if (Test-Path -LiteralPath $stagingPath) {
        Get-ChildItem -LiteralPath $stagingPath -File | Remove-Item
        Remove-Item -LiteralPath $stagingPath
    }
}
