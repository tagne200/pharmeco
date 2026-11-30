# Crée un fichier .env local avec des secrets aléatoires. Ne remplace jamais un .env existant.
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root '.env'
if (Test-Path $envFile) { Write-Host '.env existe déjà : rien n''est modifié.'; exit 0 }

function New-RandomBytes([int]$n) {
  $b = New-Object byte[] $n
  [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
  return $b
}
function New-Alnum([int]$len) {
  $chars = 'abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789'.ToCharArray()
  -join ((New-RandomBytes $len) | ForEach-Object { $chars[$_ % $chars.Length] })
}

$demo = New-Alnum 16
$content = @(
  "POSTGRES_PASSWORD=$(New-Alnum 32)",
  "MEDIFLUX_JWT_SECRET=$([Convert]::ToBase64String((New-RandomBytes 48)))",
  'MEDIFLUX_DEMO_ENABLED=true',
  "MEDIFLUX_DEMO_PASSWORD=$demo"
) -join "`n"
[IO.File]::WriteAllText($envFile, $content + "`n")
Write-Host ".env créé. Mot de passe des comptes de démonstration : $demo"
