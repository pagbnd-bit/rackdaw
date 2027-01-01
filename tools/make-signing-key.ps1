# Run once. Keeps the key outside the project, because the repository is public.
$keytool = "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"
$out = "$HOME\rackdaw-signing.p12"
if (Test-Path $out) { Write-Host "Key already exists: $out" }
else { & $keytool -genkeypair -keystore $out -storetype PKCS12 -alias rackdaw -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=RackDaw" }
if (Test-Path $out) {
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($out)) | Set-Clipboard
    Write-Host "Copied to the clipboard. Paste it into the SIGNING_KEY_BASE64 secret. Back up $out and your password."
}
