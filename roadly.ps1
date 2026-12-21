#Requires -Version 7.4
[CmdletBinding()]
param(
    [ValidateSet('trial','stable','beta','nightly')][string]$Channel='trial',
    [switch]$Publish,
    [switch]$Prepare,
    [switch]$Screenshots
)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location $PSScriptRoot
try {
    $channelName=$Channel.ToLowerInvariant()
    $repo='Gomze31/roadly'
    $sha=git rev-parse HEAD
    if ($Publish -and $channelName -eq 'trial') {throw 'Publication interdite pour un essai.'}
    $trial=$channelName -eq 'trial'
    $sdk=if($env:ANDROID_HOME){$env:ANDROID_HOME}else{"$env:LOCALAPPDATA/Android/Sdk"}
    $tools=Join-Path $sdk 'build-tools/36.0.0'
    $pin='fd785ce163d39cf00ab361b3e5c2bd4b9b49b8d074a91df59d9156b7e0f27834'
    function Assert-RoadlySource {
        if ((git rev-parse HEAD) -ne $sha -or (git status --porcelain --untracked-files=all -- . ':(exclude).claude')) { throw 'Sources modifiées ou non suivies.' }
        if ($Publish -or $Prepare) {
            if ($trial -or $env:CI) {throw 'Publication locale officielle uniquement.'}
            if ((git remote get-url origin) -ne "https://github.com/$repo.git") {throw 'Dépôt inattendu.'}
            $main=gh api "repos/$repo/commits/main" --jq .sha
            if ($main -ne $sha) {throw 'La publication exige le commit validé de main.'}
            $workflow=gh api "repos/$repo/contents/.github/workflows/release.yml?ref=$sha" -H 'Accept: application/vnd.github.raw+json'
            if ($workflow -match '^\s+push:') {throw 'Désactiver la publication concurrente par tag.'}
            $checks=gh api "repos/$repo/commits/$sha/check-runs" --jq '.check_runs[] | select(.name=="check") | .conclusion'
            if (@($checks)[0] -ne 'success') {throw 'Contrôle GitHub check manquant ou en échec.'}
        }
    }
    Assert-RoadlySource
    if ((git rev-parse --is-shallow-repository) -ne 'false'){throw 'Historique Git complet requis.'}
    $ver=./gradlew.bat -q :app:printRoadlyVersion | Select-String '^roadlyVersion code=(\d+) name=([0-9.]+)$'
    if (!$ver){throw 'Version absente.'}
    $code=[int]$ver.Matches[0].Groups[1].Value
    $name=$ver.Matches[0].Groups[2].Value
    $tasks=@('testDebugUnitTest',':core:distribution:test',':core:common:test',':core:model:test',':core:radar:test',':core:scooter:test','--parallel','--build-cache')
    if ($trial) {
        $tasks+=@(':app:assembleDebug','-Proadly.sideBySide=true')
        $apk='app/build/outputs/apk/debug/app-debug.apk'
        $name+='-essai'
    } else {
        if ($channelName -ne 'stable') {$name+="-$channelName"}
        $tasks+=@(':app:assembleRelease',"-Proadly.versionName=$name",'-Proadly.debugSignedRelease=false','--no-configuration-cache')
        $apk='app/build/outputs/apk/release/app-release.apk'
        $unsigned='app/build/outputs/apk/release/app-release-unsigned.apk'
        gitleaks git --redact --no-banner
        python tools/licenses/third_party_licenses.py --check
    }
    $dir=Join-Path $PWD "build/dist/$name"
    New-Item -ItemType Directory -Force $dir | Out-Null
    if ($Screenshots){$tasks+="-PscreenshotsDir=$dir/screens"}
    if ($env:ROADLY_ROBOLECTRIC_DIR){$tasks+="-ProbolectricDir=$env:ROADLY_ROBOLECTRIC_DIR"}
    ./gradlew.bat @tasks
    Assert-RoadlySource
    if (!$trial -and (Test-Path -LiteralPath $unsigned)) {
        if (!$Publish -and !$Prepare) {throw 'APK non signé prêt. Utiliser -Prepare sur main pour demander la signature officielle.'}
        $transfer='local-'+[guid]::NewGuid().ToString('N')
        $digest=(Get-FileHash $unsigned -Algorithm SHA256).Hash.ToLowerInvariant()
        $temp=Join-Path $dir $transfer
        New-Item -ItemType Directory $temp | Out-Null
        gh release create $transfer $unsigned -R $repo --draft --target $sha --title $transfer --notes "Transfert privé pour signature de $sha"
        try {
            $runUrl=gh workflow run release.yml -R $repo --ref main -f "transfer=$transfer" -f "digest=$digest" -f "version=$name" -f "code=$code"
            Write-Host $runUrl
            if ($runUrl -match '/runs/(\d+)') {$runId=$Matches[1]}
            else {
                Start-Sleep 5
                $runId=gh run list -R $repo -w release.yml --commit $sha --json displayTitle,databaseId --jq ".[] | select(.displayTitle==`"Signature Roadly $transfer`") | .databaseId"
            }
            if (!$runId) {throw 'Signature introuvable.'}
            gh run watch $runId -R $repo --exit-status --interval 5
            gh run download $runId -R $repo -n release-files -D $temp
            $apk=Join-Path $temp "roadly-$name.apk"
            $manifest=Get-Content (Join-Path $temp update.json) -Raw | ConvertFrom-Json
            if ($manifest.sha256 -ne (Get-FileHash $apk -Algorithm SHA256).Hash) {throw 'Fichier signé altéré.'}
        } finally {
            $draft=gh release view $transfer -R $repo --json isDraft,targetCommitish,tagName | ConvertFrom-Json
            if ($draft.isDraft -and $draft.targetCommitish -eq $sha -and $draft.tagName -eq $transfer) {
                gh release delete $transfer -R $repo --yes
            }
        }
        Assert-RoadlySource
    }
    if (!(Test-Path -LiteralPath $apk)){throw 'APK signé absent. Vérifier la clé de publication locale.'}
    $file="roadly-$name.apk"
    Copy-Item -LiteralPath $apk -Destination "$dir/$file" -Force
    $cert=& "$tools/apksigner.bat" verify --print-certs "$dir/$file"
    $certLine=@($cert | Select-String '^Signer #\d+ certificate SHA-256 digest: ')
    if ($certLine.Count -ne 1 -or (!$trial -and $certLine[0].Line -ne "Signer #1 certificate SHA-256 digest: $pin")) {throw 'Signature inattendue.'}
    $pkg=if($trial){'fr.roadly.debug'}else{'fr.roadly'}
    $identity=(& "$tools/aapt.exe" dump badging "$dir/$file" | Select-String '^package:').Line
    if (!$identity.StartsWith("package: name='$pkg' versionCode='$code' versionName='$name'")) {throw "APK inattendu $identity"}
    $hash=(Get-FileHash "$dir/$file" -Algorithm SHA256).Hash.ToLowerInvariant()
    @{versionCode=$code;versionName=$name;apk=$file;sha256=$hash;minSdk=29;commit=$sha;channel=$channelName;signerSha256=($certLine[0].Line -split ': ')[-1]} | ConvertTo-Json | Set-Content "$dir/update.json" -Encoding utf8NoBOM
    "$hash  $file" | Set-Content "$dir/SHA256SUMS"
    $prev=git describe --tags --match 'v[0-9]*' --abbrev=0 HEAD~1
    git log --no-merges --format='- %s (%h)' "$prev..HEAD" | Set-Content "$dir/CHANGELOG.md"
    Write-Host "$dir/$file  $hash"
    if ($Publish) {
        Assert-RoadlySource
        $latest=gh release view -R $repo --json tagName --jq .tagName
        $lastCode=gh api "repos/$repo/commits?sha=$latest" --jq '.[0].sha'
        if ((git rev-list --count $lastCode) -ge $code) {throw 'Version déjà distribuée ou plus récente.'}
        $flags=if ($channelName -eq 'stable') {'--latest'} else {'--prerelease'}
        gh release create "v$name" "$dir/$file" "$dir/update.json" "$dir/SHA256SUMS" -R $repo --target $sha --notes-file "$dir/CHANGELOG.md" --title "Roadly $name" $flags
    }
} finally {Pop-Location}
