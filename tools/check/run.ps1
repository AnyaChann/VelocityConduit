# Regression checks for VelocityConduit. Run from anywhere:  powershell -File run.ps1
#
# 1. mvn -o clean package                         (must build)
# 2. compile ALL sources against Adventure 5.2.0   (catches removed/changed Adventure API at compile time,
#                                                   e.g. the ClickEvent.Action.OPEN_URL crash on Velocity 4.2.1)
# 3. compile the check programs (every *.java next to this script)
# 4. the pure logic checks, no proxy: M1Check .. M32eCheck (every *Check.java here; the run refuses to start
#    when a check file is missing from the list below). run.sh runs the same list in the same order.
# 4b. web-validation-runtime.cjs: the real page script (web/js) in jsdom (optional: node + jsdom)
#     text-tools-runtime.cjs: what the text tools write; M40TextCheck reads it with the server's parser (optional: node)
#     animation-runtime.cjs: what Weditor draws of an animation; M41AnimationCheck holds the plugin to the same (optional: node)
# 4c. web-browser-acceptance.cjs, web-line-, web-m15-, web-m16-, web-m38-, web-m40-, web-overview-, web-start-, web-show-, web-animation-, web-text-, web-simple-, web-jobs-, web-long-, web-many- and web-details-acceptance.cjs: the real Weditor
#     page in Chromium against the dev mock server, with axe-core (optional: node + playwright + axe-core); web-relay-acceptance.cjs (M26):
#     the real page through the local relay against the plugin's web server with no listener (optional: + ws);
#     wiki-site-acceptance.cjs (M28): the public Wiki built from the sources, in Chromium, and the relay's /wiki
#     (not run here: real-proxy-acceptance.cjs, the example plugin on a real Velocity; see CONTRIBUTING.md)
# 5. M1Runtime / M2Runtime / M3Runtime / M4Runtime / M5Runtime / M6Runtime / M6bRuntime / M7Runtime : the real actions and the real trigger dispatch against recording fake players, a fake
#                            scheduler with a virtual clock and a real state file, run on Adventure 4.26.1 AND 5.2.0
#                            with the same compiled classes
# 7. the plugin as built, with the checks of step 3, on the oldest and the newest Velocity it supports (3.3.0, 4.4.2):
#    every pure and runtime check again with that Velocity's API and what it brings (Adventure, Guava ...) instead of
#    pom.xml's; the sources are also compiled against the newest. Velocity 4.x's API is Java 25 bytecode, so that half
#    needs JDK 25: on an older JDK it prints SKIP (VC_REQUIRE_NEWEST_VELOCITY=1 fails instead)
#
# Needs: JDK on PATH (25 for all of step 7) and Maven. The first run also needs internet to download Adventure 5.2.0 jars, the Velocity APIs
# of step 7 and, when absent from the local Maven repository, Maven Dependency Plugin 3.11.0.

$ErrorActionPreference = 'Stop'
# The regression tools live inside the repository, so two levels above this script is the Maven project root.
$project = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if (-not (Test-Path (Join-Path $project 'pom.xml'))) {
   throw "Maven project root not found at $project"
}
$work = Join-Path $env:TEMP 'vcfork-check'
# Step 7. Velocity 3.3.0 was only ever published as a snapshot.
$velocityOldest = '3.3.0-SNAPSHOT'
$velocityNewest = '4.4.2'
# The Java version $velocityNewest's API is compiled for (Velocity 4.x: 25); the plugin itself stays on Java 17.
$velocityNewestJava = 25
$adv = Join-Path $work 'adventure-5.2.0'
New-Item -ItemType Directory -Force $work, $adv | Out-Null

$advModules = 'adventure-api', 'adventure-key', 'adventure-text-minimessage', 'adventure-text-serializer-legacy',
   'adventure-text-serializer-commons', 'adventure-text-serializer-plain', 'adventure-text-serializer-json', 'adventure-text-serializer-gson'
foreach ($module in $advModules) {
   $jar = Join-Path $adv "$module-5.2.0.jar"
   if (-not (Test-Path $jar)) {
      # A busy mirror can answer 429 or drop the connection: try a few times before giving up.
      for ($attempt = 1; ; $attempt++) {
         try {
            Invoke-WebRequest -UseBasicParsing -Uri "https://repo1.maven.org/maven2/net/kyori/$module/5.2.0/$module-5.2.0.jar" -OutFile $jar -TimeoutSec 120
            break
         } catch {
            if ($attempt -ge 6) { throw }
            Start-Sleep -Seconds 5
         }
      }
   }
}

function Step($text) { Write-Host "`n=== $text" -ForegroundColor Cyan }
function Fail($text) { Write-Host "FAILED: $text" -ForegroundColor Red; exit 1 }
# M35b: a check that fails is recorded and the run goes on, so one red check does not hide the rest (as run.sh does);
# what cannot go on (the build, a compile) still stops it with Fail. The summary at the end lists every failed check.
$script:failedChecks = @()
function Keep-Going($text) { Write-Host "FAILED: $text" -ForegroundColor Red; $script:failedChecks += $text }

function Write-TestLine($line, $foreground, $background) {
   $esc = [char]27
   if ($Host.UI -and $Host.UI.SupportsVirtualTerminal) {
      # ANSI true-color avoids Windows console palette remapping.
      Write-Host "$esc[38;2;$($foreground[0]);$($foreground[1]);$($foreground[2])m$esc[48;2;$($background[0]);$($background[1]);$($background[2])m$line$esc[0m"
   } else {
      Write-Host $line -ForegroundColor $foreground[3] -BackgroundColor $background[3]
   }
}

function Show-TestOutput($output) {
   foreach ($item in $output) {
      $line = [string]$item
      if ($line -match '^\s*ok\s+') {
         Write-TestLine $line @(80, 255, 80, 'Green') @(0, 70, 160, 'DarkBlue')
      } elseif ($line -match '^\s*FAIL\s+') {
         Write-TestLine $line @(255, 255, 255, 'White') @(180, 0, 0, 'DarkRed')
      } elseif ($line -match '^\s+at\s+.+\:\d+\)?$') {
         Write-Host $line -ForegroundColor Yellow
      } else {
         Write-Host $line
      }
   }
}

function Run-JavaCheck([string[]]$arguments) {
   $ErrorActionPreference = 'Continue'
   $output = & java @arguments 2>&1
   $exitCode = $LASTEXITCODE
   $ErrorActionPreference = 'Stop'
   Show-TestOutput $output
   return $exitCode
}

Push-Location $project
try {
   Step '1. mvn -o clean package'
   mvn -o -q clean package
   if ($LASTEXITCODE -ne 0) { Fail 'maven build' }
   # This helper goal belongs to Maven Dependency Plugin, which is not guaranteed to be cached.
   # Pin the version and allow this one bootstrap step to resolve it online; all build/test work stays offline.
   mvn -q org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath "-DincludeScope=compile" "-Dmdep.outputFile=$work\cp.txt"
   if ($LASTEXITCODE -ne 0) { Fail 'dependency:build-classpath' }

   $entries = ((Get-Content "$work\cp.txt" -Raw).Trim() -split ';')
   $without = $entries | Where-Object { (Split-Path $_ -Leaf) -notmatch '^adventure-' }
   $adventure5 = (Get-ChildItem $adv -Filter *.jar).FullName
   $cp4 = ($entries -join ';') + ';target\classes'
   $cp5 = (($without + $adventure5) -join ';') + ';target\classes'

   Step '2. compile all sources against Adventure 5.2.0'
   $out5 = Join-Path $work 'out-adv5'
   Remove-Item $out5 -Recurse -Force -ErrorAction SilentlyContinue
   New-Item -ItemType Directory $out5 | Out-Null
   $sources = (Get-ChildItem src\main\java -Recurse -Filter *.java).FullName
   javac -encoding UTF-8 -proc:none -nowarn -cp (($without + $adventure5) -join ';') -d $out5 $sources
   if ($LASTEXITCODE -ne 0) { Fail 'sources do not compile against Adventure 5.2.0' }
   Write-Host 'ok'

   Step '3. compile the check programs'
   $outChecks = Join-Path $work 'out-checks'
   Remove-Item $outChecks -Recurse -Force -ErrorAction SilentlyContinue
   New-Item -ItemType Directory $outChecks | Out-Null
   $checkSources = (Get-ChildItem $PSScriptRoot -Filter *.java).FullName
   # Run javac as a child process with OS-level stdout/stderr redirection.
   # Windows PowerShell 5.1 can promote native stderr (e.g. JAVA_TOOL_OPTIONS) to NativeCommandError
   # before $LASTEXITCODE is inspected, even when the streams are redirected by PowerShell.
   $javacStdout = Join-Path $work 'compile-checks.stdout.log'
   $javacStderr = Join-Path $work 'compile-checks.stderr.log'
   Remove-Item $javacStdout, $javacStderr -Force -ErrorAction SilentlyContinue
   $javacArguments = @('-encoding', 'UTF-8', '-proc:none', '-nowarn', '-cp', $cp4, '-d', $outChecks) + $checkSources
   # Quote each argument because this project can live under a path containing spaces.
   $quotedJavacArguments = $javacArguments | ForEach-Object { '"' + ([string]$_).Replace('"', '\"') + '"' }
   $javacProcess = Start-Process -FilePath (Get-Command javac -ErrorAction Stop).Path `
      -ArgumentList ($quotedJavacArguments -join ' ') -NoNewWindow -Wait -PassThru `
      -RedirectStandardOutput $javacStdout -RedirectStandardError $javacStderr
   $javacExit = $javacProcess.ExitCode
   if ($javacExit -ne 0) {
      if (Test-Path $javacStdout) { Get-Content $javacStdout | ForEach-Object { Write-Host "$_" } }
      if (Test-Path $javacStderr) { Get-Content $javacStderr | ForEach-Object { Write-Host "$_" } }
      Fail 'check programs do not compile'
   }

   Step '4. pure logic checks'
   $pureChecks = @('M1Check', 'M2Check', 'M3Check', 'M4Check', 'M5Check', 'M6Check', 'M6bCheck', 'M7Check', 'DebugLogCheck', 'StartupConsoleCheck', 'M8aCheck', 'M8a2Check', 'M8aQaCheck', 'M8bCheck', 'M8cCheck', 'M8dCheck', 'M8eCheck', 'M8fCheck', 'M8gCheck', 'M8hCheck', 'M9aCheck', 'M9bCheck', 'M9cCheck', 'M9dCheck', 'YamlSourcePatcherCheck', 'M10aCheck', 'M10bCheck', 'M10cCheck', 'M10dCheck', 'M10eCheck', 'M10fCheck', 'M10gCheck', 'M10hCheck', 'M10iCheck', 'M11aCheck', 'M11bCheck', 'M11cCheck', 'M12aCheck', 'M12bCheck', 'M12cCheck', 'M12dCheck', 'M13FormatDetectionCheck', 'M13ConfigsCheck', 'M13I18nWikiCheck', 'M13GateBCheck', 'M13F2Check', 'M13F3Check', 'M13F4Check', 'M13F4StepCheck', 'M13F4SubCheck', 'M13F4WebCheck', 'M13F5Check', 'M13F6Check', 'M13F7Check', 'M13F8Check', 'M13F9Check', 'M14FlowMapCheck', 'M15dCheck', 'M15aCheck', 'M15bCheck', 'M15cCheck', 'M15d6Check', 'M15c5Check', 'M16aCheck', 'M16bCheck', 'M16cGoldenCheck', 'M16cCheck', 'M16dCheck', 'M16DependencyCheck', 'M16VocabularyCheck', 'M17ReferenceCheck', 'M17FCheck', 'M17GCheck', 'M17ICheck', 'M18LimitsCheck', 'M20HistoryCheck', 'M30ParityCheck', 'M31CommandDryRunCheck', 'M32ApiCheck', 'M32bCheck', 'M32cCheck', 'M32dCheck', 'M32eCheck', 'M33aCheck', 'M33bCheck', 'M33cCheck', 'M33dCheck', 'M33eCheck', 'M33fCheck', 'M33gCheck', 'M34aHelpCheck', 'M34aMistakesCheck', 'M34aLogCheck', 'M34bGlossaryCheck', 'M34bReloadCheck', 'M34cFailureCheck', 'ApiBoundaryCheck', 'DefaultsFormatCheck', 'ConnectAnywhereCheck', 'ToggleBackupCheck', 'RelayTunnelCheck', 'ChecksMapCheck', 'LinkCheck', 'WarningsCheck', 'ReleaseVersionCheck', 'M35aReferencesCheck', 'M37BlankEventCheck', 'M38aDefaultsCheck', 'M38dCheck', 'M38cCheck', 'M38bPresetCheck', 'M39bPagesCheck', 'M40StateCheck', 'M40NotesCheck', 'M40PlayersCheck', 'M40OverviewCheck', 'M40StartCheck', 'M40ShowCheck', 'M40TextCheck', 'M40SimpleCheck', 'M40JobsCheck', 'M41AnimationCheck', 'M43EngineCheck', 'M43CommandsCheck', 'M43CommandPartsCheck', 'M43ActionsCheck', 'M43PlainCheck', 'M43ChatCheck', 'M44ChatCheck', 'M44PagesCheck', 'M43ConditionsCheck', 'M43EventsCheck', 'M43ScreensCheck', 'M44CountsCheck', 'M44WindowsCheck', 'M44ChestCheck', 'M43BranchesCheck', 'GamePicturesCheck', 'GuardsCheck', 'ConfigMigrationCheck', 'InjectionGuardCheck')
   foreach ($file in Get-ChildItem (Join-Path $PSScriptRoot '*Check.java')) {
      if ($pureChecks -notcontains $file.BaseName) { Fail "$($file.BaseName) is not in the check list of run.ps1 (and run.sh)" }
   }
   foreach ($check in $pureChecks) {
      Write-Host "-- $check"
      $code = Run-JavaCheck @('-cp', "$cp4;$outChecks", $check)
      if ($code -ne 0) { Keep-Going $check }
   }

   Step '4b. web runtime validation check (optional: node + jsdom)' 
   # Drives the real page script (web/js/*.js, in index.html order) in jsdom to prove per-field mapping at runtime. Optional tooling: with no node or
   # no jsdom the harness prints SKIP and exits 0, so the Java-only path is never blocked.
   if (Get-Command node -ErrorAction SilentlyContinue) {
      & node (Join-Path $PSScriptRoot 'web-validation-runtime.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'web validation runtime check' }
      & node (Join-Path $PSScriptRoot 'text-tools-runtime.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'text tools runtime check' }
      & node (Join-Path $PSScriptRoot 'animation-runtime.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'animation runtime check' }
   } else {
      Write-Host 'SKIP web validation runtime check: node not on PATH'
   }

   Step '4c. real-browser acceptance (optional: node + playwright + axe-core)'
   # Drives the real Weditor page in Chromium against the dev mock server and runs an axe-core WCAG scan. Optional
   # tooling: with no node, playwright, axe-core or Chromium the harness prints SKIP and exits 0. It does not replace a run
   # against the real plugin on a Velocity proxy (docs/M13F_ACCEPTANCE.md).
   if (Get-Command node -ErrorAction SilentlyContinue) {
      & node (Join-Path $PSScriptRoot 'web-browser-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-line-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Line browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-m15-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'M15 browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-m16-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'M16 browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-m38-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'M38 browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-m40-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'M40 browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-overview-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Overview browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-start-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Start page browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-parts-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Parts of a command browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-branches-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Branches browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-events-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Events browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-show-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Show me browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-animation-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Animation creator browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-screens-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Menu creator browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-text-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Text tools browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-simple-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Simple first browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-jobs-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Everyday jobs browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-long-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Long contents browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-many-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Many definitions browser acceptance' }
      & node (Join-Path $PSScriptRoot 'web-details-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'Small details browser acceptance' }
      # M34b: every screen at three widths, in both themes and both languages
      & node (Join-Path $PSScriptRoot 'web-polish-sweep.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'M34b polish sweep' }
      # M26: the plugin side runs from the compiled checks (RelayTunnelCheck host mode)
      $env:VC_RELAY_JAVA_CP = "$cp4;$outChecks"
      & node (Join-Path $PSScriptRoot 'web-relay-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'relay acceptance' }
      # M28: the public Wiki, built from the sources and opened in Chromium; the relay's /wiki leads to it
      & node (Join-Path $PSScriptRoot 'wiki-site-acceptance.cjs')
      if ($LASTEXITCODE -ne 0) { Keep-Going 'wiki site acceptance' }
   } else {
      Write-Host 'SKIP browser acceptance: node not on PATH'
   }

   Step '5. runtime checks on Adventure 4.26.1'
   foreach ($check in 'M1Runtime', 'M2Runtime', 'M3Runtime', 'M4Runtime', 'M5Runtime', 'M6Runtime', 'M6bRuntime', 'M7Runtime') {
      Write-Host "-- $check"
      $code = Run-JavaCheck @('--add-opens', 'java.base/java.lang=ALL-UNNAMED', '-cp', "$cp4;$outChecks", $check)
      if ($code -ne 0) { Keep-Going "$check on 4.26.1" }
   }

   Step '6. runtime checks on Adventure 5.2.0'
   foreach ($check in 'M1Runtime', 'M2Runtime', 'M3Runtime', 'M4Runtime', 'M5Runtime', 'M6Runtime', 'M6bRuntime', 'M7Runtime') {
      Write-Host "-- $check"
      $code = Run-JavaCheck @('--add-opens', 'java.base/java.lang=ALL-UNNAMED', '-cp', "$cp5;$outChecks", $check)
      if ($code -ne 0) { Keep-Going "$check on 5.2.0" }
   }

   # The released jar is built once, against pom.xml's Velocity, and runs on every supported one: a class, method or
   # field the plugin links to that the oldest lacks or the newest changed fails here, not on a server.
   $runtimeChecks = @('M1Runtime', 'M2Runtime', 'M3Runtime', 'M4Runtime', 'M5Runtime', 'M6Runtime', 'M6bRuntime', 'M7Runtime')
   # java prints its settings on stderr; run it through cmd so PowerShell 5.1 does not turn those lines into errors.
   $javaSpec = cmd /c "java -XshowSettings:properties -version 2>&1" | Select-String 'java\.specification\.version = (\d+)'
   $javaFeature = if ($javaSpec) { [int]$javaSpec.Matches[0].Groups[1].Value } else { 0 }
   foreach ($velocity in $velocityOldest, $velocityNewest) {
      Step "7. the built plugin on Velocity $velocity"
      if ($velocity -eq $velocityNewest -and $javaFeature -lt $velocityNewestJava) {
         if ($env:VC_REQUIRE_NEWEST_VELOCITY -eq '1') { Fail "Velocity $velocity needs Java $velocityNewestJava, this is Java $javaFeature (VC_REQUIRE_NEWEST_VELOCITY=1)" }
         Write-Host "SKIP Velocity ${velocity}: its API needs Java $velocityNewestJava, this is Java $javaFeature"
         continue
      }
      mvn -q "-Dvelocity.version=$velocity" org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath "-DincludeScope=compile" "-Dmdep.outputFile=$work\cp-velocity.txt"
      if ($LASTEXITCODE -ne 0) { Fail "dependency:build-classpath for Velocity $velocity" }
      $cpv = (Get-Content "$work\cp-velocity.txt" -Raw).Trim()
      if ($velocity -eq $velocityNewest) {
         $outV = Join-Path $work 'out-velocity'
         Remove-Item $outV -Recurse -Force -ErrorAction SilentlyContinue
         New-Item -ItemType Directory $outV | Out-Null
         javac -encoding UTF-8 -proc:none -nowarn -cp $cpv -d $outV $sources
         if ($LASTEXITCODE -ne 0) { Fail "sources do not compile against Velocity $velocity" }
      }
      foreach ($check in $pureChecks + $runtimeChecks) {
         Write-Host "-- $check"
         $code = Run-JavaCheck @('--add-opens', 'java.base/java.lang=ALL-UNNAMED', '-cp', "$cpv;target\classes;$outChecks", $check)
         if ($code -ne 0) { Keep-Going "$check on Velocity $velocity" }
      }
   }
   if ($script:failedChecks.Count -gt 0) {
      Write-Host "`n$($script:failedChecks.Count) CHECK(S) FAILED:" -ForegroundColor Red
      $script:failedChecks | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
      exit 1
   }
   Write-Host "`nALL CHECKS PASSED" -ForegroundColor Green
} finally {
   Pop-Location
}
