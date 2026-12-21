# =====================================================================
#  Akari Face - i-upload sa GitHub at kunin ang APK (Windows)
#  Paano gamitin: i-double-click ang  UPLOAD-WINDOWS.bat
#  Hindi kailangan ng git. Kailangan lang ng GitHub token (tingnan ang README).
# =====================================================================
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$ProgressPreference = 'SilentlyContinue'
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path

function Say($text, $color = 'White') { Write-Host $text -ForegroundColor $color }
function Fail($text) { Say ""; Say "HINDI NATULOY: $text" 'Red'; Say ""; Read-Host "Pindutin ang Enter para isara"; exit 1 }

Say ""
Say "=== Akari Face: Upload sa GitHub + Build APK ===" 'Magenta'
Say ""

$User = (Read-Host "GitHub username").Trim()
$Repo = (Read-Host "Pangalan ng repository [akari-face-app]").Trim()
if (-not $Repo) { $Repo = 'akari-face-app' }
$sec = Read-Host "GitHub token (hindi ito lalabas sa screen)" -AsSecureString
$Token = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)).Trim()
if (-not $User -or -not $Token) { Fail "Kailangan ang username at token." }

$Headers = @{
    Authorization          = "token $Token"
    Accept                 = 'application/vnd.github+json'
    'User-Agent'           = 'akari-face-uploader'
    'X-GitHub-Api-Version' = '2022-11-28'
}

function Api($Method, $Path, $Body = $null) {
    $p = @{ Uri = "https://api.github.com$Path"; Method = $Method; Headers = $Headers }
    if ($Body -ne $null) {
        $p.Body = [Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 20 -Compress))
        $p.ContentType = 'application/json; charset=utf-8'
    }
    Invoke-RestMethod @p
}
function StatusOf($err) { try { return [int]$err.Exception.Response.StatusCode } catch { return 0 } }

# --- 1. check token ---------------------------------------------------
try { $me = Api GET '/user' } catch { Fail "Mali o expired ang token. Gumawa ng bago (tingnan ang README)." }
if ($me.login -ne $User) { Say "Paalala: ang token ay para kay '$($me.login)', gagamitin iyon." 'Yellow'; $User = $me.login }
Say "OK: naka-login bilang $User" 'Green'

# --- 2. repository ----------------------------------------------------
$repoInfo = $null
try { $repoInfo = Api GET "/repos/$User/$Repo" } catch {
    if ((StatusOf $_) -ne 404) { Fail "Hindi ma-check ang repository: $($_.Exception.Message)" }
}
if (-not $repoInfo) {
    Say "Gumagawa ng Private repository '$Repo'..."
    try { $repoInfo = Api POST '/user/repos' @{ name = $Repo; private = $true; auto_init = $true; description = 'Akari Face Attendance Android app' } }
    catch { Fail "Hindi makagawa ng repository. Siguraduhing naka-check ang 'repo' sa token." }
    Start-Sleep -Seconds 4
}
$Branch = $repoInfo.default_branch
if (-not $Branch) { $Branch = 'main' }

# empty repository? create a first commit so we can add files on top
$headSha = $null
try { $headSha = (Api GET "/repos/$User/$Repo/git/ref/heads/$Branch").object.sha } catch {
    Say "Walang laman ang repository, gumagawa ng unang commit..."
    $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("# $Repo`n"))
    Api PUT "/repos/$User/$Repo/contents/README.md" @{ message = 'Initial commit'; content = $b64; branch = $Branch } | Out-Null
    Start-Sleep -Seconds 2
    $headSha = (Api GET "/repos/$User/$Repo/git/ref/heads/$Branch").object.sha
}
$baseTree = (Api GET "/repos/$User/$Repo/git/commits/$headSha").tree.sha
Say "OK: repository $User/$Repo (branch $Branch)" 'Green'

# --- 3. upload all files in ONE commit --------------------------------
$skip = '(^|/)(\.git|build|\.gradle|\.idea)(/|$)|\.zip$|\.apk$|^app/akari-face\.keystore$|^local\.properties$'
$files = Get-ChildItem -Path $Root -Recurse -File -Force | ForEach-Object {
    $rel = $_.FullName.Substring($Root.Length).TrimStart('\', '/').Replace('\', '/')
    if ($rel -notmatch $skip) { [pscustomobject]@{ Rel = $rel; Full = $_.FullName } }
}
if (-not ($files | Where-Object { $_.Rel -eq '.github/workflows/build.yml' })) { Fail "Wala ang .github/workflows/build.yml sa folder. I-unzip ulit ang project." }

Say "Ina-upload ang $(@($files).Count) files..."
$tree = @()
$i = 0
foreach ($f in $files) {
    $i++
    Write-Host ("  [{0}/{1}] {2}" -f $i, @($files).Count, $f.Rel)
    $content = [Convert]::ToBase64String([IO.File]::ReadAllBytes($f.Full))
    $blob = Api POST "/repos/$User/$Repo/git/blobs" @{ content = $content; encoding = 'base64' }
    $tree += @{ path = $f.Rel; mode = '100644'; type = 'blob'; sha = $blob.sha }
}
try {
    $newTree = Api POST "/repos/$User/$Repo/git/trees" @{ base_tree = $baseTree; tree = $tree }
    $commit = Api POST "/repos/$User/$Repo/git/commits" @{ message = "Akari Face app upload $(Get-Date -Format 'yyyy-MM-dd HH:mm')"; tree = $newTree.sha; parents = @($headSha) }
    Api PATCH "/repos/$User/$Repo/git/refs/heads/$Branch" @{ sha = $commit.sha; force = $false } | Out-Null
} catch {
    Fail "Hindi na-save ang files. Kadalasan: kulang ang token, i-check ang 'workflow' sa token (kailangan para sa .github/workflows). Detalye: $($_.Exception.Message)"
}
Say "OK: na-upload na lahat (commit $($commit.sha.Substring(0,7)))" 'Green'

# --- 4. wait for the build --------------------------------------------
Say ""
Say "Hinihintay ang build sa GitHub Actions (mga 3-5 minuto)..." 'Cyan'
$run = $null
for ($t = 0; $t -lt 120; $t++) {
    Start-Sleep -Seconds 10
    try { $runs = Api GET "/repos/$User/$Repo/actions/runs?head_sha=$($commit.sha)&per_page=1" } catch { continue }
    if ($runs.total_count -gt 0) {
        $run = $runs.workflow_runs[0]
        Write-Host ("  {0}  status: {1}" -f (Get-Date -Format 'HH:mm:ss'), $run.status)
        if ($run.status -eq 'completed') { break }
    } else {
        Write-Host ("  {0}  naghihintay na magsimula..." -f (Get-Date -Format 'HH:mm:ss'))
    }
}
if (-not $run) { Fail "Hindi nagsimula ang build. Buksan ang https://github.com/$User/$Repo/actions at i-check kung naka-enable ang Actions." }
if ($run.status -ne 'completed') { Fail "Matagal ang build. Tingnan sa $($run.html_url)" }

$Desktop = [Environment]::GetFolderPath('Desktop')
$Tmp = Join-Path $env:TEMP "akari-face-$($run.id)"
New-Item -ItemType Directory -Force -Path $Tmp | Out-Null

if ($run.conclusion -eq 'success') {
    $arts = Api GET "/repos/$User/$Repo/actions/runs/$($run.id)/artifacts"
    if ($arts.total_count -lt 1) { Fail "Walang APK na nakita sa build. Tingnan sa $($run.html_url)" }
    $zip = Join-Path $Tmp 'apk.zip'
    Invoke-WebRequest -Uri $arts.artifacts[0].archive_download_url -Headers $Headers -OutFile $zip -UseBasicParsing
    Expand-Archive -Path $zip -DestinationPath $Tmp -Force
    $apk = Get-ChildItem -Path $Tmp -Recurse -Filter *.apk | Select-Object -First 1
    $dest = Join-Path $Desktop $apk.Name
    Copy-Item $apk.FullName $dest -Force
    Say ""
    Say "TAPOS NA! Nasa Desktop na ang APK:" 'Green'
    Say "  $dest" 'Green'
    Say ""
    Say "Kopyahin ito sa tablet at i-install."
} else {
    Say ""
    Say "PUMALYA ANG BUILD ($($run.conclusion)). Kinukuha ang error..." 'Red'
    try {
        $logZip = Join-Path $Tmp 'logs.zip'
        Invoke-WebRequest -Uri "https://api.github.com/repos/$User/$Repo/actions/runs/$($run.id)/logs" -Headers $Headers -OutFile $logZip -UseBasicParsing
        Expand-Archive -Path $logZip -DestinationPath (Join-Path $Tmp 'logs') -Force
        $logFile = Join-Path $Desktop 'akari-face-build-error.txt'
        Get-ChildItem (Join-Path $Tmp 'logs') -Recurse -Filter *.txt | Get-Content | Set-Content $logFile
        $hits = Select-String -Path $logFile -Pattern 'What went wrong|error:|FAILURE:' -Context 0, 8 | Select-Object -First 6
        Say ""
        foreach ($h in $hits) { Say $h.Line 'Yellow'; $h.Context.PostContext | ForEach-Object { Say "   $_" } ; Say "" }
        Say "Buong log: $logFile" 'Cyan'
        Say "I-send ang file na iyan (o screenshot ng nasa itaas) kay Claude." 'Cyan'
    } catch {
        Say "Hindi makuha ang log. Buksan: $($run.html_url)" 'Yellow'
    }
}
Say ""
Read-Host "Pindutin ang Enter para isara"
