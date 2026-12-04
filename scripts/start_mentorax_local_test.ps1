$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$secretFile = Join-Path $repoRoot 'local_test_data/mentorax-backend.env'
$verificationTokenFile = Join-Path $repoRoot 'local_test_data/mentorax-preflight-token.txt'
$provisioningTokenFile = Join-Path $repoRoot 'local_test_data/mentorax-provisioning-token.txt'
$caFile = Join-Path $repoRoot 'local_test_data/mysql-tls/ca.pem'

if (-not (Test-Path -LiteralPath $secretFile -PathType Leaf)) {
    throw 'Local test credentials are missing. Initialize the dedicated test database first.'
}
if (-not (Test-Path -LiteralPath $caFile -PathType Leaf)) {
    throw 'The local test CA file is missing. Start the dedicated MySQL setup first.'
}

$values = @{}
$tokenKey = 'MENTORAX_LOCAL_TEST_VERIFICATION_TOKEN'
$provisioningTokenKey = 'MENTORAX_LOCAL_TEST_PROVISIONING_TOKEN'
foreach ($line in [IO.File]::ReadAllLines($secretFile)) {
    if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) { continue }
    $separator = $line.IndexOf('=')
    if ($separator -le 0) { throw 'Malformed local test credential file.' }
    $key = $line.Substring(0, $separator)
    $value = $line.Substring($separator + 1)
    if ($key -notin @('DB_USERNAME', 'DB_PASSWORD', 'DB_CA_PEM_PATH', 'JWT_SECRET', $tokenKey, $provisioningTokenKey)) {
        throw 'Unexpected key in local test credential file.'
    }
    if ($values.ContainsKey($key)) { throw 'Duplicate key in local test credential file.' }
    if ([string]::IsNullOrWhiteSpace($value)) { throw 'A required local test setting is blank.' }
    $values[$key] = $value
}

foreach ($key in @('DB_USERNAME', 'DB_PASSWORD', 'DB_CA_PEM_PATH', 'JWT_SECRET')) {
    if (-not $values.ContainsKey($key)) { throw 'A required local test setting is missing.' }
}
foreach ($key in @($tokenKey, $provisioningTokenKey)) {
  if (-not $values.ContainsKey($key)) {
    $random = [byte[]]::new(32)
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $generator.GetBytes($random)
    $generator.Dispose()
    $generatedToken = [Convert]::ToBase64String($random).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    [IO.File]::AppendAllText($secretFile, "${key}=${generatedToken}`n", [Text.UTF8Encoding]::new($false))
    $values[$key] = $generatedToken
  }
  if ($values[$key].Length -lt 43) { throw 'A local verification token is not sufficiently strong.' }
}
[IO.File]::WriteAllText($verificationTokenFile, $values[$tokenKey], [Text.UTF8Encoding]::new($false))
[IO.File]::WriteAllText($provisioningTokenFile, $values[$provisioningTokenKey], [Text.UTF8Encoding]::new($false))
if ([IO.Path]::GetFullPath($values['DB_CA_PEM_PATH']) -ne [IO.Path]::GetFullPath($caFile)) {
    throw 'Local test CA path does not match the dedicated CA file.'
}

$environmentKeys = @(
    'DB_USERNAME',
    'DB_PASSWORD',
    'DB_CA_PEM_PATH',
    'JWT_SECRET',
    $tokenKey,
    $provisioningTokenKey,
    'SPRING_PROFILES_ACTIVE',
    'MAVEN_USER_HOME'
)
$previousEnvironment = @{}
foreach ($key in $environmentKeys) {
    $previousEnvironment[$key] = [Environment]::GetEnvironmentVariable(
        $key, [EnvironmentVariableTarget]::Process)
}

$locationPushed = $false
try {
    $env:DB_USERNAME = $values['DB_USERNAME']
    $env:DB_PASSWORD = $values['DB_PASSWORD']
    $env:DB_CA_PEM_PATH = $values['DB_CA_PEM_PATH']
    $env:JWT_SECRET = $values['JWT_SECRET']
    $env:MENTORAX_LOCAL_TEST_VERIFICATION_TOKEN = $values[$tokenKey]
    $env:MENTORAX_LOCAL_TEST_PROVISIONING_TOKEN = $values[$provisioningTokenKey]
    $env:SPRING_PROFILES_ACTIVE = 'local-test'
    $env:MAVEN_USER_HOME = Join-Path $repoRoot '.maven-home'

    $dockerState = docker inspect --format '{{.State.Status}}' mentorax-dataset-v2-test-mysql 2>$null
    if ($LASTEXITCODE -ne 0 -or $dockerState -ne 'running') {
        throw 'The dedicated Mentorax test MySQL container is not running.'
    }

    Push-Location (Join-Path $repoRoot 'alumni-connect')
    $locationPushed = $true
    & .\mvnw.cmd spring-boot:run
    exit $LASTEXITCODE
}
finally {
    $cleanupFailed = $false
    foreach ($key in $environmentKeys) {
        try {
            [Environment]::SetEnvironmentVariable(
                $key, $previousEnvironment[$key], [EnvironmentVariableTarget]::Process)
        }
        catch {
            $cleanupFailed = $true
        }
    }
    if ($locationPushed) {
        try {
            Pop-Location
        }
        catch {
            $cleanupFailed = $true
        }
    }
    if ($cleanupFailed) {
        throw 'Local-test launcher cleanup failed.'
    }
}
