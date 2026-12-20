$prototype = Join-Path $PSScriptRoot 'prototype\lan-prototype.ps1'
if (-not (Test-Path -LiteralPath $prototype -PathType Leaf)) {
    Write-Error "Prototype-Wrapper wurde nicht gefunden: $prototype"
    exit 1
}

& $prototype @args
exit $LASTEXITCODE
