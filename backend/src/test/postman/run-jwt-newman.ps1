param([ValidateRange(1024, 65535)][int] $ApiPort = 18084, [switch] $AcoesConta)

$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$jar = Join-Path $backend 'target/maragobus-0.0.1-SNAPSHOT.jar'
if (-not (Test-Path -LiteralPath $jar)) {
    throw 'Compile o backend com mvnw.cmd package antes de executar o Newman.'
}

function Invoke-Checked([string] $Command, [string[]] $Arguments) {
    & $Command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Command terminou com codigo $LASTEXITCODE." }
}

function Resolve-JavaExecutable {
    $config = New-Object Diagnostics.ProcessStartInfo
    $config.FileName = 'java.exe'
    $config.Arguments = '-XshowSettings:properties -version'
    $config.UseShellExecute = $false
    $config.RedirectStandardError = $true
    $config.CreateNoWindow = $true
    $probe = [Diagnostics.Process]::Start($config)
    try {
        $settings = $probe.StandardError.ReadToEnd()
        $probe.WaitForExit()
        if ($probe.ExitCode -ne 0 -or $settings -notmatch '(?m)^\s*java\.home = (.+)$') {
            throw 'Nao foi possivel identificar o executavel Java.'
        }
        return (Join-Path $Matches[1].Trim() 'bin/java.exe')
    } finally {
        $probe.Dispose()
    }
}

$java = Resolve-JavaExecutable
$container = 'maragobus-jwt-' + [guid]::NewGuid().ToString('N')
$api = $null
$started = $false
$logs = Join-Path $backend "target/$container"
$baseUrl = "http://127.0.0.1:$ApiPort"
$previousKey = [Environment]::GetEnvironmentVariable('JWT_SECRET_BASE64', 'Process')
$previousActionKey = [Environment]::GetEnvironmentVariable('ACOES_CONTA_CHAVE_BASE64', 'Process')
try {
    Invoke-Checked docker @('run', '--rm', '-d', '--name', $container, '-p', '127.0.0.1::5432',
        '-e', 'POSTGRES_DB=maragobus_jwt_newman', '-e', 'POSTGRES_USER=newman',
        '-e', 'POSTGRES_PASSWORD=newman_ficticio', 'postgres:15-alpine') | Out-Null
    $started = $true
    $portBinding = Invoke-Checked docker @('port', $container, '5432/tcp')
    if ($portBinding -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Porta PostgreSQL inesperada.' }
    $database = "jdbc:postgresql://127.0.0.1:$($Matches[1])/maragobus_jwt_newman"
    $ready = $false
    for ($i = 0; $i -lt 30; $i++) {
        docker exec $container pg_isready -h 127.0.0.1 -U newman -d maragobus_jwt_newman | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'PostgreSQL descartavel nao iniciou.' }

    $key = New-Object byte[] 32
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $random.GetBytes($key)
        $env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($key)
        if ($AcoesConta) {
            $random.GetBytes($key)
            $env:ACOES_CONTA_CHAVE_BASE64 = [Convert]::ToBase64String($key)
        }
    } finally {
        [Array]::Clear($key, 0, $key.Length)
        $random.Dispose()
    }
    $api = Start-Process -FilePath $java -ArgumentList @('-jar', ('"' + $jar + '"'),
        '--server.address=127.0.0.1', "--server.port=$ApiPort",
        '--spring.config.import=', '--spring.profiles.active=curso-local',
        "--spring.datasource.url=$database", '--spring.datasource.username=newman',
        '--spring.datasource.password=newman_ficticio',
        "--spring.flyway.url=$database", '--spring.flyway.user=newman', '--spring.flyway.password=newman_ficticio',
        '--spring.flyway.enabled=true', '--spring.jpa.hibernate.ddl-auto=validate',
        '--maragobus.reservas.fechamento-ponto-inativo.cron=-') -WorkingDirectory (Join-Path $backend 'target') `
        -WindowStyle Hidden -PassThru -RedirectStandardOutput "$logs.out.log" -RedirectStandardError "$logs.err.log"

    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        if ($api.HasExited) { throw "API encerrou. Consulte $logs.out.log e $logs.err.log." }
        if ((Test-Path "$logs.out.log") -and (Select-String -Path "$logs.out.log" -SimpleMatch 'Started MaragobusApplication' -Quiet)) {
            $ready = $true
            break
        }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "API nao iniciou. Consulte $logs.out.log e $logs.err.log." }

    Get-Content -Raw (Join-Path $PSScriptRoot 'jwt-fixtures.sql') |
        docker exec -i $container psql -v ON_ERROR_STOP=1 -U newman -d maragobus_jwt_newman
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao carregar as contas ficticias.' }

    if ($AcoesConta) {
        Invoke-Checked npx.cmd @('--yes', '--package=newman@6.2.2', '--', 'node',
            (Join-Path $PSScriptRoot 'run-acoes-conta-newman.cjs'), $baseUrl, $container)
    } else {
        Invoke-Checked npx.cmd @('--yes', 'newman@6.2.2', 'run', (Join-Path $PSScriptRoot 'Jwt.postman_collection.json'),
            '--env-var', "baseUrl=$baseUrl", '--ignore-redirects', '--timeout-request', '10000')
    }
} finally {
    try {
        if ($api -and -not $api.HasExited) {
            $api.Kill()
            if (-not $api.WaitForExit(10000)) { throw 'O processo local da API nao encerrou.' }
        }
    } finally {
        [Environment]::SetEnvironmentVariable('JWT_SECRET_BASE64', $previousKey, 'Process')
        [Environment]::SetEnvironmentVariable('ACOES_CONTA_CHAVE_BASE64', $previousActionKey, 'Process')
        if ($started) { Invoke-Checked docker @('stop', $container) | Out-Null }
    }
}
