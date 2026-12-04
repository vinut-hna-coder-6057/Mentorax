$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$credentialFile = Join-Path $repoRoot 'local_test_data/mentorax-mysql.env'
$composeFile = Join-Path $repoRoot 'docker-compose.mentorax-test.yml'
if (-not (Test-Path -LiteralPath $credentialFile -PathType Leaf)) {
    throw 'Dedicated local MySQL credentials are missing.'
}

$allowed = @('MYSQL_DATABASE', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_ROOT_PASSWORD', 'MYSQL_ROOT_HOST')
$loaded = @{}
foreach ($line in [IO.File]::ReadAllLines($credentialFile)) {
    if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) { continue }
    $separator = $line.IndexOf('=')
    if ($separator -le 0) { throw 'Malformed local MySQL credential file.' }
    $key = $line.Substring(0, $separator)
    if ($key -notin $allowed -or $loaded.ContainsKey($key)) {
        throw 'Unexpected or duplicate key in local MySQL credential file.'
    }
    $value = $line.Substring($separator + 1)
    if ([string]::IsNullOrWhiteSpace($value)) { throw 'A required local MySQL setting is blank.' }
    $loaded[$key] = $value
}
foreach ($key in $allowed) {
    if (-not $loaded.ContainsKey($key)) { throw 'A required local MySQL setting is missing.' }
    [Environment]::SetEnvironmentVariable($key, $loaded[$key], 'Process')
}
if ($loaded['MYSQL_DATABASE'] -ne 'mentorax_test' -or
    $loaded['MYSQL_USER'] -ne 'mentorax_test_app' -or
    $loaded['MYSQL_ROOT_HOST'] -ne 'localhost') {
    throw 'Local MySQL credentials do not identify the dedicated Mentorax test schema and user.'
}

Push-Location $repoRoot
try {
    docker compose -f $composeFile up -d mentorax-test-mysql
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed to start the dedicated local test database.' }

    # Export only the public CA certificate from the running database container;
    # the private key remains inside its separately named Docker volume.
    $caTarget = Join-Path $repoRoot 'local_test_data/mysql-tls/ca.pem'
    docker cp 'mentorax-dataset-v2-test-mysql:/etc/mysql/local-tls/ca.pem' $caTarget *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Could not export the local test CA certificate.' }

    $health = 'starting'
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        $health = docker inspect --format '{{.State.Health.Status}}' mentorax-dataset-v2-test-mysql
        if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the dedicated MySQL health status.' }
        if ($health -eq 'healthy') { break }
        if ($health -eq 'unhealthy') { throw 'The dedicated MySQL health check reported unhealthy.' }
        Start-Sleep -Seconds 2
    }
    if ($health -ne 'healthy') {
        throw 'The dedicated MySQL container did not reach healthy state.'
    }
    'MENTORAX_TEST_MYSQL_HEALTHY host=127.0.0.1 port=3309 schema=mentorax_test'
}
finally {
    foreach ($key in $allowed) { [Environment]::SetEnvironmentVariable($key, $null, 'Process') }
    Pop-Location
}
