param(
    [switch]$Build,
    [switch]$PushOnly,
    [switch]$NoServe,
    [string]$ConnectIP = "",
    [int]$Port = 8765
)

& (Join-Path $PSScriptRoot "app\bridge\playx-bridge.ps1") @PSBoundParameters
