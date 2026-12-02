param(
    [switch]$Once,
    [switch]$Watch,
    [switch]$PerFile,
    [int]$IntervalSeconds = 15,
    [string]$Message = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = $PSScriptRoot
$env:GIT_TERMINAL_PROMPT = "0"

function Sync-Changes {
    Push-Location $RepoRoot
    try {
        # Ensure repo commits always attribute to the GitHub account for contribution graph tracking.
        $email = (& git config --local user.email 2>$null)
        if (-not $email) {
            & git config --local user.name "hellogravitagency-maker"
            & git config --local user.email "310904353+hellogravitagency-maker@users.noreply.github.com"
        }

        $statusLines = @(& git status --porcelain | Where-Object { $_ -and $_.Trim().Length -gt 0 })
        if ($statusLines.Count -eq 0) {
            return $false
        }

        if ($PerFile) {
            foreach ($line in $statusLines) {
                $rawPath = $line.Substring(3).Trim().Trim('"')
                if ($rawPath -match ' -> (.+)$') { $rawPath = $Matches[1].Trim('"') }
                & git add --all -- $rawPath
                $staged = @(& git diff --cached --name-only)
                if ($staged.Count -gt 0) {
                    $name = Split-Path $rawPath -Leaf
                    $msg = if ($Message) { "$Message ($name)" } else { "chore: update $name" }
                    & git commit -m $msg
                }
            }
        } else {
            & git add -A
            $staged = @(& git diff --cached --name-only)
            if ($staged.Count -eq 0) {
                return $false
            }
            $summary = ($staged | Select-Object -First 3 | ForEach-Object { Split-Path $_ -Leaf }) -join ", "
            if ($staged.Count -gt 3) { $summary += " (+$($staged.Count - 3) more)" }
            $msg = if ($Message) { $Message } else { "chore: update $summary" }
            & git commit -m $msg
        }

        & git push origin main
        Write-Host "[$(Get-Date -Format 'HH:mm:ss')] Pushed contributions to origin/main." -ForegroundColor Green
        return $true
    } finally {
        Pop-Location
    }
}

if ($Once -or (-not $Watch)) {
    $did = Sync-Changes
    if (-not $did) {
        Write-Host "Working tree clean — nothing new to push." -ForegroundColor DarkGray
    }
}

if ($Watch) {
    Write-Host "Watching $RepoRoot every ${IntervalSeconds}s for contributions (Ctrl+C to stop)..." -ForegroundColor Cyan
    while ($true) {
        try {
            Sync-Changes | Out-Null
        } catch {
            Write-Host "[$(Get-Date -Format 'HH:mm:ss')] Sync retry next cycle: $_" -ForegroundColor Yellow
        }
        Start-Sleep -Seconds $IntervalSeconds
    }
}
