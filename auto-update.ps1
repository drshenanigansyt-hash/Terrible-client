# Keeps Terrible Client up to date in one mods folder.
# Leave the window open: new versions are installed whenever Minecraft is closed.
param(
	[string]$ModsFolder,
	[switch]$Once
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$repo = 'drshenanigansyt-hash/Terrible-client'
$branch = 'claude/busy-ptolemy-ftk67p'
$jarName = 'terribleclient-1.0.0.jar'
$dataFolder = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'TerribleClientUpdater'
$folderFile = Join-Path $dataFolder 'mods-folder.txt'
$versionFile = Join-Path $dataFolder 'installed.txt'
$downloaded = Join-Path $dataFolder 'download.jar'

function Say($text) {
	Write-Host ('[{0:HH:mm:ss}] {1}' -f (Get-Date), $text)
}

function Test-GameRunning {
	# Any Java program counts, so an unusual launcher can't be missed
	return [bool](Get-Process -Name 'java', 'javaw' -ErrorAction SilentlyContinue)
}

function Move-ExtraJars {
	$extraBackup = Join-Path $dataFolder 'extra-jars'
	$others = Get-ChildItem -LiteralPath $ModsFolder -Filter 'terribleclient*.jar' -ErrorAction SilentlyContinue |
		Where-Object { $_.Name -ne $jarName }
	foreach ($other in $others) {
		try {
			New-Item -ItemType Directory -Force -Path $extraBackup | Out-Null
			$dest = Join-Path $extraBackup ($other.Name + '.' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
			Move-Item -LiteralPath $other.FullName -Destination $dest -Force
			Say "Moved extra copy $($other.Name) out of the mods folder (use only $jarName)"
		} catch {
			Say "WARNING: remove the extra copy $($other.Name), or Minecraft may load the wrong one"
		}
	}
}

function Get-LatestVersion {
	$url = "https://api.github.com/repos/$repo/commits?path=$jarName&sha=$branch&per_page=1"
	return @(Invoke-RestMethod -Uri $url -Headers @{ 'User-Agent' = 'updater' })[0].sha
}

function Test-Jar($path) {
	Add-Type -AssemblyName System.IO.Compression.FileSystem
	try {
		$zip = [IO.Compression.ZipFile]::OpenRead($path)
		try {
			return $null -ne $zip.GetEntry('fabric.mod.json')
		} finally {
			$zip.Dispose()
		}
	} catch {
		return $false
	}
}

New-Item -ItemType Directory -Force -Path $dataFolder | Out-Null
if (-not $ModsFolder -and (Test-Path -LiteralPath $folderFile)) {
	$ModsFolder = (Get-Content -LiteralPath $folderFile -Raw).Trim()
}
while (-not $ModsFolder -or -not (Test-Path -LiteralPath $ModsFolder -PathType Container)) {
	if ($ModsFolder) {
		Say "Folder not found: $ModsFolder"
	}
	$ModsFolder = (Read-Host 'Drag the mods folder of your main profile here and press Enter').Trim(' ', '"', "'")
}
Set-Content -LiteralPath $folderFile -Value $ModsFolder

$target = Join-Path $ModsFolder $jarName
Move-ExtraJars
Say "Watching for new versions. Mods folder: $ModsFolder"

$ready = $null
$nextCheck = Get-Date
while ($true) {
	try {
		if ((Get-Date) -ge $nextCheck) {
			# GitHub allows 60 anonymous checks an hour
			$nextCheck = (Get-Date).AddMinutes(2)
			$latest = Get-LatestVersion
			$installed = ''
			if ((Test-Path -LiteralPath $target) -and (Test-Path -LiteralPath $versionFile)) {
				$installed = (Get-Content -LiteralPath $versionFile -Raw).Trim()
			}
			if ($latest -and $latest -ne $installed -and $latest -ne $ready) {
				$ready = $null
				Invoke-WebRequest -UseBasicParsing -Uri "https://raw.githubusercontent.com/$repo/$latest/$jarName" -OutFile $downloaded
				if (-not (Test-Jar $downloaded)) {
					throw 'the download was damaged'
				}
				$ready = $latest
				Say 'New version downloaded. It will be installed once Minecraft is closed.'
			}
		}
		if ($ready -and -not (Test-GameRunning)) {
			Move-ExtraJars
			Copy-Item -LiteralPath $downloaded -Destination $target -Force
			Set-Content -LiteralPath $versionFile -Value $ready
			Say "Installed version $($ready.Substring(0, 7))"
			$ready = $null
		}
	} catch {
		Say "Will try again: $($_.Exception.Message)"
	}
	if ($Once) {
		break
	}
	Start-Sleep -Seconds 5
}
