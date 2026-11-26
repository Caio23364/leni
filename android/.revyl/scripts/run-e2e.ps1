<#
.SYNOPSIS
  Leni E2E no Revyl: compila, envia o APK, abre um device Android na nuvem, percorre
  TODAS as telas/módulos, salva screenshot + hierarquia UI de cada passo e gera um relatório.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File .revyl\scripts\run-e2e.ps1
  powershell -File .revyl\scripts\run-e2e.ps1 -SkipBuild            # reaproveita o APK já compilado
  powershell -File .revyl\scripts\run-e2e.ps1 -BuildId <uuid>       # usa um build já enviado ao Revyl
  powershell -File .revyl\scripts\run-e2e.ps1 -KeepSession          # não encerra o device no final

  Saída: android\.revyl\reports\<yyyyMMdd-HHmmss>\  (screenshots/, hierarchy/, REPORT.md, results.json)
  Também mantém android\.revyl\reports\latest.txt apontando para a última execução.
#>
param(
    [switch]$SkipBuild,
    [string]$BuildId = "",
    [switch]$KeepSession,
    [string]$AppId = "032a8b29-2b0c-4cc9-b884-cab9fab6a024"
)

$ErrorActionPreference = "Continue"
$androidDir = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$stamp      = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir     = Join-Path $androidDir ".revyl\reports\$stamp"
$shotDir    = Join-Path $outDir "screenshots"
$hierDir    = Join-Path $outDir "hierarchy"
New-Item -ItemType Directory -Force -Path $shotDir, $hierDir | Out-Null
Set-Content -Path (Join-Path $androidDir ".revyl\reports\latest.txt") -Value $outDir

$results = New-Object System.Collections.Generic.List[object]
$script:idx = 0
$script:sessionStarted = $false

function Rvl { & revyl -C $androidDir @args 2>&1 }

function Wait-Ms([int]$ms = 1200) { Rvl device wait --duration-ms $ms | Out-Null }

# Executa ações do passo, depois captura screenshot + hierarquia e registra PASS/FAIL.
function Step {
    param([string]$Group, [string]$Name, [scriptblock]$Action, [int]$SettleMs = 800)
    $script:idx++
    $id   = "{0:D2}_{1}" -f $script:idx, ($Name -replace '[^\w\-]', '_')
    $log  = New-Object System.Collections.Generic.List[string]
    $ok   = $true
    $sw   = [Diagnostics.Stopwatch]::StartNew()
    try {
        $out = & $Action
        foreach ($l in @($out)) {
            if ($null -ne $l) { $log.Add("$l") }
            if ("$l" -match '^(Error|error:)') { $ok = $false }
        }
    } catch {
        $ok = $false; $log.Add("EXC: $($_.Exception.Message)")
    }
    Wait-Ms $SettleMs
    $png = Join-Path $shotDir "$id.png"
    Rvl device screenshot --out $png | Out-Null
    Rvl device hierarchy | Out-File -Encoding utf8 (Join-Path $hierDir "$id.xml")
    if (-not (Test-Path $png)) { $ok = $false; $log.Add("screenshot ausente") }
    $sw.Stop()
    $status = if ($ok) { "PASS" } else { "FAIL" }
    Write-Host ("[{0}] {1,-14} {2}  ({3:N1}s)" -f $status, $Group, $Name, $sw.Elapsed.TotalSeconds)
    $results.Add([pscustomobject]@{
        id = $id; group = $Group; name = $Name; status = $status
        seconds = [math]::Round($sw.Elapsed.TotalSeconds, 1)
        screenshot = "screenshots/$id.png"; log = ($log -join "`n")
    })
}

function Tap      { param($t) Rvl device tap --target $t }
function TypeText { param($t, $v) Rvl device tap --target $t | Out-Null; Rvl device type --target $t --text $v --clear-first=false }
function Swipe    { param($d) Rvl device swipe --direction $d }

try {
    # ---------- 1) BUILD ----------
    $apk = Join-Path $androidDir "app\build\outputs\apk\debug\app-debug.apk"
    if (-not $SkipBuild -and -not $BuildId) {
        Write-Host ">> Compilando (testDebugUnitTest + assembleDebug)..."
        $jdk = "$env:USERPROFILE\.gradle\jdks\temurin-17"
        if (Test-Path $jdk) { $env:JAVA_HOME = $jdk }
        if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
        $gradle = if (Test-Path (Join-Path $androidDir "gradlew.bat")) { Join-Path $androidDir "gradlew.bat" }
                  else { (Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists" -Filter gradle.bat -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1).FullName }
        & $gradle -p $androidDir "-Dorg.gradle.java.home=$env:JAVA_HOME" testDebugUnitTest assembleDebug --no-daemon 2>&1 |
            Tee-Object -FilePath (Join-Path $outDir "gradle.log") | Select-Object -Last 3
        if ($LASTEXITCODE -ne 0) { throw "Build/testes unitários falharam (ver gradle.log)" }
    }

    # ---------- 2) UPLOAD ----------
    if (-not $BuildId) {
        if (-not (Test-Path $apk)) { throw "APK não encontrado: $apk" }
        Write-Host ">> Enviando APK ao Revyl..."
        $up = Rvl build upload --file $apk --app $AppId --pin --yes | Out-String
        Set-Content (Join-Path $outDir "upload.log") $up
        if ($up -match 'Build ID:\s*([0-9a-f-]{36})') { $BuildId = $Matches[1] } else { throw "Não consegui ler o Build ID:`n$up" }
    }
    Write-Host ">> Build: $BuildId"

    # ---------- 3) DEVICE ----------
    Write-Host ">> Iniciando device Android..."
    $start = Rvl device start --platform android --build-version-id $BuildId --no-open | Out-String
    Set-Content (Join-Path $outDir "device-start.log") $start
    if ($start -notmatch 'Device ready') { throw "Device não ficou pronto:`n$start" }
    $script:sessionStarted = $true
    if ($start -match 'Live View:\s*(\S+)') { $liveView = $Matches[1] } else { $liveView = "" }

    # ---------- 4) ROTEIRO ----------
    # DISCLAIMER & ONBOARDING
    Step "Onboarding" "disclaimer_aceite"       { Tap "I Understand and Agree" }
    Step "Onboarding" "step1_welcome"           { }
    Step "Onboarding" "step2_profile"           { Tap "Next" }
    Step "Onboarding" "step3_insulins"          { Tap "Next" }
    Step "Onboarding" "step3_basal_dose_keep"   { TypeText "Fixed daily basal dose (U/day - optional)" "18"; Tap "Fiasp" }
    Step "Onboarding" "step4_ai_tour"           { Tap "Next" }
    Step "Onboarding" "concluir_onboarding"     { Tap "Finish & Start" } 1200
    # HOME
    Step "Home"     "estado_inicial"           { }
    Step "Home"     "calibrar_dialogo"         { Tap "Capillary" }
    Step "Home"     "calibrar_128_virgula"     { TypeText "Glucose (mg/dL)" "128,5"; Tap "Save" }
    Step "Home"     "refeicao_dialogo"         { Tap "Meal" }
    Step "Home"     "refeicao_45g"             { TypeText "Carbohydrates (g)" "45,5"; TypeText "What did you eat?" "Arroz integral, feijão e frango"; Tap "Save" }
    Step "Home"     "insulina_dialogo"         { Tap "Insulin" }
    Step "Home"     "insulina_4_5U"            { TypeText "Units (U)" "4,5"; Tap "Save" }
    Step "Home"     "insight_got_it"           { Tap "Got it" }
    Step "Home"     "timeline"                 { Swipe up }
    Step "Home"     "ver_aviso_novamente"      { Tap "View notice again" }
    Step "Home"     "fechar_aviso"             { Tap "Close" }
    # MÉTRICAS
    Step "Metricas" "topo"                     { Tap "Metrics" }
    Step "Metricas" "rodape_historico"         { Swipe up }
    # GUIA
    Step "Guia"     "calculadora_topo"         { Tap "Guide" }
    Step "Guia"     "busca_corretor_iorgute"   { TypeText "Search food by name (e.g., rice, yogurt, bread)" "iorgute" }
    Step "Guia"     "busca_iogurte_resultados" { Tap "iogurte" } 6000
    Step "Guia"     "calculadora_dose"         { Swipe up }
    Step "Guia"     "insulinas_catalogo"       { Swipe down; Tap "Insulins" }
    Step "Guia"     "insulinas_busca_ryzodeg"  { TypeText "Pesquisar marca ou princípio ativo" "Ryzodeg" }
    Step "Guia"     "insulinas_aplicar"        { Tap "Ryzodeg" }
    Step "Guia"     "insulinas_consumo"        { Swipe up }
    Step "Guia"     "sensores"                 { Tap "Sensors" }
    Step "Guia"     "bulas_metformina"         { Tap "Labels"; TypeText "Medication (e.g., metformin, prednisone)" "metformina"; Rvl device tap --x 940 --y 435 } 5000
    # ASSISTENTE (com TTS + Modo Live + Ações Rápidas)
    Step "Assistente" "chat_inicial"           { Tap "Assistant" }
    # CONFIGURAÇÕES
    Step "Config"   "sensores_health_connect"  { Tap "Settings" }
    Step "Config"   "metas_perfil"             { Tap "Targets & Profile" }
    Step "Config"   "metas_imc"                { Swipe up }
    Step "Config"   "personalizar_modulos"     { Tap "Customize" }
    Step "Config"   "personalizar_ordem"       { Swipe up }
    Step "Config"   "android_auto"             { Tap "Android Auto" }
    Step "Config"   "ia_sistema"               { Tap "AI & System" }
    Step "Config"   "ia_voz_live_2027"         { Swipe up }
    Step "Config"   "ia_atualizacoes_reabrir"  { Swipe up }
    Step "Config"   "verificar_atualizacao"    { Tap "Verificar atualização agora" } 3000
    # VOLTA À HOME (persistência dos dados após navegar)
    Step "Home"     "estado_final_persistencia" { Tap "Home" }
    Step "Home"     "insulina_pre_mistura"     { Tap "Insulin" }
    Step "Home"     "cancelar_dialogo"         { Tap "Cancel" }

    # ---------- 5) PERFORMANCE ----------
    Write-Host ">> Coletando CPU/RAM..."
    $job = Start-Job { param($d) & revyl -C $d device perf 2>&1 } -ArgumentList $androidDir
    Wait-Job $job -Timeout 10 | Out-Null
    $perf = Receive-Job $job; Stop-Job $job -ErrorAction SilentlyContinue; Remove-Job $job -Force -ErrorAction SilentlyContinue
    $perf | Out-File -Encoding utf8 (Join-Path $outDir "perf.txt")
    Rvl device logs 2>&1 | Select-Object -First 400 | Out-File -Encoding utf8 (Join-Path $outDir "device-logs.txt")
}
catch {
    Write-Host "!! ERRO FATAL: $($_.Exception.Message)" -ForegroundColor Red
    $results.Add([pscustomobject]@{ id = "00_fatal"; group = "Infra"; name = "execucao"; status = "FAIL"; seconds = 0; screenshot = ""; log = $_.Exception.Message })
}
finally {
    if ($script:sessionStarted -and -not $KeepSession) { Rvl device stop -s 0 | Out-Null }

    # ---------- 6) RELATÓRIO ----------
    $pass = @($results | Where-Object { $_.status -eq "PASS" }).Count
    $fail = @($results | Where-Object { $_.status -eq "FAIL" }).Count
    $results | ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 (Join-Path $outDir "results.json")

    $md = New-Object System.Collections.Generic.List[string]
    $md.Add("# Leni — Relatório E2E Revyl ($stamp)")
    $md.Add("")
    $md.Add("- Build Revyl: ``$BuildId``")
    if ($liveView) { $md.Add("- Sessão: $liveView") }
    $md.Add("- Resultado: **$pass PASS / $fail FAIL** de $($results.Count) passos")
    $md.Add("- Perf: ``perf.txt`` • Logs: ``device-logs.txt``, ``gradle.log``")
    $md.Add("")
    $md.Add("| # | Grupo | Passo | Status | Tempo |")
    $md.Add("|---|-------|-------|--------|-------|")
    foreach ($r in $results) { $md.Add("| $($r.id) | $($r.group) | $($r.name) | $($r.status) | $($r.seconds)s |") }
    $md.Add("")
    foreach ($g in ($results | Group-Object group)) {
        $md.Add("## $($g.Name)")
        foreach ($r in $g.Group) {
            $md.Add("### $($r.id) — $($r.status)")
            if ($r.screenshot) { $md.Add("![$($r.name)]($($r.screenshot))") }
            if ($r.status -eq "FAIL" -and $r.log) { $md.Add(""); $md.Add('```'); $md.Add($r.log); $md.Add('```') }
            $md.Add("")
        }
    }
    $md | Set-Content -Encoding utf8 (Join-Path $outDir "REPORT.md")

    Write-Host ""
    Write-Host "== $pass PASS / $fail FAIL ==  Relatório: $(Join-Path $outDir 'REPORT.md')"
    if ($fail -gt 0) { exit 1 }
}

