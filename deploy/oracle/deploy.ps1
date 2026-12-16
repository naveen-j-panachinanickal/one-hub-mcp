# One Hub: build on this PC and deploy to the Oracle Cloud server.
# Usage (PowerShell, from the repo folder):
#   .\deploy\oracle\deploy.ps1 -Ip 1.2.3.4 -Key C:\Users\you\.ssh\oracle-one-hub.key
# First run asks for the hub password (the one you type when connecting claude.ai).
# (or reads it from %USERPROFILE%\.one-hub\hub-password.txt if that file exists).
# Later runs reuse it from the server, so re-run this after every code change
# or with -SecretsOnly after re-linking Gmail (java -jar target\one-hub.jar link-gmail).
param(
  [Parameter(Mandatory)] [string] $Ip,
  [Parameter(Mandatory)] [string] $Key,
  [string] $HostName = "",          # default: <ip with dashes>.sslip.io (free, no domain needed)
  [string] $AdminUser = "",         # the owner's hub name; default: keep the server's, else "admin"
  [switch] $SecretsOnly
)
$ErrorActionPreference = "Stop"
$repo = Resolve-Path "$PSScriptRoot\..\.."
if (-not $HostName) { $HostName = ($Ip -replace '\.', '-') + ".sslip.io" }
$target = "ubuntu@$Ip"
$sshOpts = @("-i", $Key, "-o", "StrictHostKeyChecking=accept-new")
$secrets = Join-Path $env:USERPROFILE ".one-hub"

$stage = Join-Path $env:TEMP "one-hub-deploy"
Remove-Item -Recurse -Force $stage -ErrorAction SilentlyContinue
New-Item -ItemType Directory $stage | Out-Null
Copy-Item "$secrets\google-credentials.json" $stage
Copy-Item -Recurse "$secrets\gmail-tokens" $stage
# The "Web application" Google client, for linking Gmail on the hub's web pages (optional).
$web = Test-Path "$secrets\google-web-credentials.json"
if ($web) { Copy-Item "$secrets\google-web-credentials.json" $stage }

if ($SecretsOnly) {
  # Only the owner's PC-linked tokens are replaced; other users' folders (users/) are never touched.
  ssh @sshOpts $target "mkdir -p /tmp/one-hub-secrets"
  scp @sshOpts -r "$stage\*" "${target}:/tmp/one-hub-secrets/"
  ssh @sshOpts $target "sudo rm -rf /var/lib/one-hub/gmail-tokens && sudo cp -r /tmp/one-hub-secrets/* /var/lib/one-hub/ && sudo chown -R onehub:onehub /var/lib/one-hub && sudo chmod -R go-rwx /var/lib/one-hub && rm -rf /tmp/one-hub-secrets && sudo systemctl restart one-hub && echo Secrets updated."
  Remove-Item -Recurse -Force $stage
  exit 0
}

Write-Host "== Building one-hub.jar"
Push-Location $repo
& .\mvnw.cmd -q -DskipTests package
Pop-Location
Copy-Item "$repo\target\one-hub.jar" $stage
# Bash needs LF line endings; a Windows checkout may have CRLF.
$sh = (Get-Content "$PSScriptRoot\setup-server.sh" -Raw) -replace "`r`n", "`n"
[IO.File]::WriteAllText((Join-Path $stage "setup-server.sh"), $sh)
# Windows PowerShell treats any stderr from ssh/apt as a fatal error under "Stop".
$ErrorActionPreference = "Continue"

# Reuse the password already on the server, else ask once.
$pw = ssh @sshOpts $target "sudo sed -n 's/^ONEHUB_PASSWORD=//p' /etc/one-hub.env 2>/dev/null"
$pwFile = Join-Path $secrets "hub-password.txt"
if (-not $pw -and (Test-Path $pwFile)) { $pw = (Get-Content $pwFile -Raw).Trim() }
if (-not $pw) {
  $sec = Read-Host "Choose a hub password (12+ characters)" -AsSecureString
  $pw = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}
if ($pw.Length -lt 12) { throw "Password must be 12+ characters" }
if (-not $AdminUser) { $AdminUser = ssh @sshOpts $target "sudo sed -n 's/^ONEHUB_ADMIN_USER=//p' /etc/one-hub.env 2>/dev/null" }
if (-not $AdminUser) { $AdminUser = "admin" }

Write-Host "== Uploading to $Ip"
ssh @sshOpts $target "rm -rf ~/one-hub-deploy && mkdir -p ~/one-hub-deploy"
scp @sshOpts -r "$stage\*" "${target}:~/one-hub-deploy/"
Remove-Item -Recurse -Force $stage

Write-Host "== Running setup on the server"
$pwQuoted = "'" + ($pw -replace "'", "'\''") + "'"
ssh @sshOpts $target "cd ~/one-hub-deploy && sudo ONEHUB_PASSWORD=$pwQuoted ONEHUB_HOST=$HostName ONEHUB_ADMIN_USER=$AdminUser bash setup-server.sh; rc=`$?; rm -rf ~/one-hub-deploy; exit `$rc"
if ($LASTEXITCODE -ne 0) { throw "Server setup failed (exit $LASTEXITCODE)" }
Write-Host ""
Write-Host "claude.ai connector URL: https://$HostName/mcp"
Write-Host "Dashboard: https://$HostName/dashboard  (owner name: $AdminUser)"
