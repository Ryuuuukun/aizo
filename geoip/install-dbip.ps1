param(
    [ValidatePattern('^\d{4}-(0[1-9]|1[0-2])$')]
    [string]$Release = [DateTime]::UtcNow.ToString('yyyy-MM'),

    [ValidatePattern('^[a-fA-F0-9]{40}$')]
    [string]$Sha1
)

$ErrorActionPreference = 'Stop'
$source = "https://download.db-ip.com/free/dbip-city-lite-$Release.mmdb.gz"
$destination = Join-Path $PSScriptRoot 'dbip-city-lite.mmdb'
$work = Join-Path $PSScriptRoot ([Guid]::NewGuid().ToString() + '.part')
$archive = $work + '.gz.part'

try {
    Invoke-WebRequest -Uri $source -OutFile $archive
    $compressed = [IO.File]::OpenRead($archive)
    try {
        $stream = [IO.Compression.GZipStream]::new($compressed, [IO.Compression.CompressionMode]::Decompress)
        try {
            $output = [IO.File]::Create($work)
            try { $stream.CopyTo($output) } finally { $output.Dispose() }
        } finally { $stream.Dispose() }
    } finally { $compressed.Dispose() }

    if ($Sha1 -and
        (Get-FileHash -LiteralPath $work -Algorithm SHA1).Hash -ne $Sha1 -and
        (Get-FileHash -LiteralPath $archive -Algorithm SHA1).Hash -ne $Sha1) {
        throw 'Контрольная сумма базы DB-IP не совпала.'
    }

    [IO.File]::Move($work, $destination, $true)
    Get-Item -LiteralPath $destination
} finally {
    Remove-Item -LiteralPath $work, $archive -Force -ErrorAction SilentlyContinue
}
