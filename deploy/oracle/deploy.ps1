# One Hub: build on this PC and deploy to the Oracle Cloud server.
# Usage (PowerShell, from the repo folder):
#   .\deploy\oracle\deploy.ps1 -Ip 1.2.3.4 -Key C:\Users\you\.ssh\oracle-one-hub.key
# First run needs -OwnerEmail (your main Gmail: you sign in to the hub with Google using it).
# Later runs reuse it from the server, so re-run this after every code change
# or with -SecretsOnly after re-linking Gmail (java -jar target\one-hub.jar link-gmail).
param(
  [Parameter(Mandatory)] [string] $Ip,
  [Parameter(Mandatory)] [string] $Key,
  [string] $HostName = "",          # default: <ip with dashes>.sslip.io (free, no domain needed)
  [string] $OwnerEmail = "",        # your main Gmail; default: keep the server's
  [string] $WebUrl = "",            # the web app (e.g. https://one-for-many.vercel.app); default: keep the server's, "none" = hub's own pages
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

# Reuse the owner's address already on the server, unless a new one is given.
if (-not $OwnerEmail) { $OwnerEmail = ssh @sshOpts $target "sudo sed -n 's/^ONEHUB_OWNER_EMAIL=//p' /etc/one-hub.env 2>/dev/null" }
if (-not $OwnerEmail) { throw "Give -OwnerEmail you@gmail.com (your main Gmail) on the first deploy" }

# Same for the web app's address (dashboard and Claude's connect page).
if (-not $WebUrl) { $WebUrl = ssh @sshOpts $target "sudo sed -n 's/^ONEHUB_WEB_URL=//p' /etc/one-hub.env 2>/dev/null" }
if ($WebUrl -eq "none") { $WebUrl = "" }

Write-Host "== Uploading to $Ip"
ssh @sshOpts $target "rm -rf ~/one-hub-deploy && mkdir -p ~/one-hub-deploy"
scp @sshOpts -r "$stage\*" "${target}:~/one-hub-deploy/"
Remove-Item -Recurse -Force $stage

Write-Host "== Running setup on the server"
$ownerQuoted = "'" + ($OwnerEmail -replace "'", "") + "'"
$webQuoted = "'" + ($WebUrl -replace "'", "") + "'"
ssh @sshOpts $target "cd ~/one-hub-deploy && sudo ONEHUB_OWNER_EMAIL=$ownerQuoted ONEHUB_WEB_URL=$webQuoted ONEHUB_HOST=$HostName bash setup-server.sh; rc=`$?; rm -rf ~/one-hub-deploy; exit `$rc"
if ($LASTEXITCODE -ne 0) { throw "Server setup failed (exit $LASTEXITCODE)" }
Write-Host ""
Write-Host "claude.ai connector URL: https://$HostName/mcp"
$dash = if ($WebUrl) { "$WebUrl/dashboard" } else { "https://$HostName/dashboard" }
Write-Host "Dashboard: $dash  (sign in with Google as $OwnerEmail)"
