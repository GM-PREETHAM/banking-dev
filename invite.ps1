param([Parameter(Mandatory)][ValidateSet('STAFF','ADMIN','SECURITY')] [string]$Role)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$rng=[Security.Cryptography.RandomNumberGenerator]::Create()
$sha=[Security.Cryptography.SHA256]::Create()
try {
    $bytes=New-Object byte[] 24
    $rng.GetBytes($bytes)
    $token=[BitConverter]::ToString($bytes).Replace('-','')
    $digest=[BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($token))).Replace('-','')
} finally {
    $rng.Dispose()
    $sha.Dispose()
}
if ($token.Length -ne 48 -or $digest.Length -ne 64) { throw 'Invalid invitation material' }
$sql="INSERT INTO aroha_phase1.access_invite(digest,role) VALUES(decode('$digest','hex'),'$($Role.ToUpperInvariant())');"
$sql | docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U bank_dev -d banking
if ($LASTEXITCODE -ne 0) { throw 'Invitation insert failed' }
Write-Output $token
