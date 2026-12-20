$python = Get-Command python -CommandType Application -ErrorAction SilentlyContinue
if (-not $python) {
    Write-Error 'Python wurde nicht im PATH gefunden.'
    exit 1
}

$previousPythonPath = $env:PYTHONPATH
$dependencies = Join-Path $PSScriptRoot '.deps'
$sourceRoot = Split-Path -Parent $PSScriptRoot
try {
    $pythonPaths = @($sourceRoot)
    if (Test-Path -LiteralPath $dependencies -PathType Container) {
        $pythonPaths += $dependencies
    }
    if ($previousPythonPath) {
        $pythonPaths += $previousPythonPath
    }
    $env:PYTHONPATH = $pythonPaths -join [IO.Path]::PathSeparator
    & $python.Source (Join-Path $PSScriptRoot 'lan_prototype.py') @args
    $result = $LASTEXITCODE
} finally {
    $env:PYTHONPATH = $previousPythonPath
}
exit $result
