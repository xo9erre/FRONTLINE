# Allege un export CurseForge pour GitHub (limite : 25 Mo par fichier via le
# site web, 100 Mo via GitHub Desktop).
# Garde manifest.json, modlist.html et les fichiers de overrides/ qui ne sont
# pas exclus par scripts/exclude.txt. Ecrit export\modpack.zip.
# Lance par PREPARER-EXPORT.bat (glisser-deposer). Aucun droit admin requis.
# Compatible Windows PowerShell 5.1 et PowerShell 7.
param([string]$Source)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$ExportDir = Join-Path $Root 'export'
$Out = Join-Path $ExportDir 'modpack.zip'
$LimitMB = 25

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Pick-File {
    try {
        Add-Type -AssemblyName System.Windows.Forms
        $dlg = New-Object System.Windows.Forms.OpenFileDialog
        $dlg.Title = "Choisir l'export CurseForge (.zip)"
        $dlg.Filter = 'Export CurseForge (*.zip)|*.zip'
        $dlg.InitialDirectory = [Environment]::GetFolderPath('UserProfile') + '\Downloads'
        if ($dlg.ShowDialog() -eq 'OK') { return $dlg.FileName }
    } catch { }
    return $null
}

function ConvertTo-Rx([string]$p) {
    $sb = New-Object System.Text.StringBuilder
    $i = 0
    while ($i -lt $p.Length) {
        if ($p.Substring($i).StartsWith('**/')) { [void]$sb.Append('(?:.*/)?'); $i += 3; continue }
        if ($p.Substring($i).StartsWith('**')) { [void]$sb.Append('.*'); $i += 2; continue }
        $c = $p[$i]
        if ($c -eq '*') { [void]$sb.Append('[^/]*') }
        elseif ($c -eq '?') { [void]$sb.Append('[^/]') }
        else { [void]$sb.Append([regex]::Escape([string]$c)) }
        $i++
    }
    return New-Object System.Text.RegularExpressions.Regex ('^' + $sb.ToString() + '$')
}

if (-not $Source) { $Source = Pick-File }
if (-not $Source -or -not (Test-Path -LiteralPath $Source)) {
    Write-Host "Aucun fichier choisi. Glisse l'export CurseForge (.zip) sur PREPARER-EXPORT.bat." -ForegroundColor Yellow
    exit 1
}
$Source = (Resolve-Path -LiteralPath $Source).Path

$include = @(); $keep = @()
foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot 'exclude.txt') -Encoding UTF8) {
    $l = $line.Trim()
    if ($l -eq '' -or $l.StartsWith('#')) { continue }
    if ($l.StartsWith('!')) { $keep += ConvertTo-Rx $l.Substring(1) } else { $include += ConvertTo-Rx $l }
}

New-Item -ItemType Directory -Force -Path $ExportDir | Out-Null
$tmp = Join-Path $ExportDir 'modpack.zip.tmp'
if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Force }

$src = [System.IO.Compression.ZipFile]::OpenRead($Source)
$dst = [System.IO.Compression.ZipFile]::Open($tmp, 'Create')
$kept = @(); $removed = 0; $removedBytes = 0; $hasManifest = $false
try {
    foreach ($e in $src.Entries) {
        $name = $e.FullName.Replace('\', '/')
        if ($name.EndsWith('/')) { continue }
        $take = $false
        if ($name -eq 'manifest.json') { $take = $true; $hasManifest = $true }
        elseif ($name -eq 'modlist.html') { $take = $true }
        elseif ($name.StartsWith('overrides/')) {
            $rel = $name.Substring(10)
            $excluded = $false
            foreach ($r in $include) { if ($r.IsMatch($rel)) { $excluded = $true; break } }
            if ($excluded) { foreach ($r in $keep) { if ($r.IsMatch($rel)) { $excluded = $false; break } } }
            if ($excluded) { $removed++; $removedBytes += $e.Length } else { $take = $true }
        }
        if ($take) {
            $ne = $dst.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Optimal)
            $in = $e.Open(); $os = $ne.Open()
            try { $in.CopyTo($os) } finally { $os.Dispose(); $in.Dispose() }
            $kept += [pscustomobject]@{ Name = $name; Size = $e.Length }
        }
    }
} finally { $dst.Dispose(); $src.Dispose() }

if (-not $hasManifest) {
    Remove-Item -LiteralPath $tmp -Force
    Write-Host "Ce zip n'est pas un export CurseForge (manifest.json absent)." -ForegroundColor Red
    exit 1
}

# Un seul export dans le dossier
Get-ChildItem -LiteralPath $ExportDir -Filter *.zip | Remove-Item -Force
Move-Item -LiteralPath $tmp -Destination $Out -Force

$sizeMB = [math]::Round((Get-Item -LiteralPath $Out).Length / 1MB, 2)
Write-Host ''
Write-Host ("Export prepare : export\modpack.zip ({0} Mo)" -f $sizeMB) -ForegroundColor Green
Write-Host ("{0} fichiers inutiles retires ({1} Mo)." -f $removed, [math]::Round($removedBytes / 1MB, 1))
$jars = $kept | Where-Object { $_.Name -like 'overrides/mods/*.jar' }
if ($jars) {
    Write-Host 'Mods hors CurseForge inclus :'
    $jars | ForEach-Object { Write-Host ('  - ' + $_.Name.Substring(15)) }
}
if ($sizeMB -gt $LimitMB) {
    Write-Host ''
    Write-Host ("ATTENTION : plus de {0} Mo. Plus gros fichiers gardes :" -f $LimitMB) -ForegroundColor Yellow
    $kept | Sort-Object Size -Descending | Select-Object -First 10 |
        ForEach-Object { Write-Host ('  {0,8:N1} Mo  {1}' -f ($_.Size / 1MB), $_.Name) }
    Write-Host 'Ajoute-les a scripts\exclude.txt, ou envoie avec GitHub Desktop (limite 100 Mo).'
    exit 2
}
Write-Host ''
Write-Host "Etape suivante : GitHub Desktop > Commit > Push." -ForegroundColor Cyan
exit 0
