#!/usr/bin/env bash
# Regression checks for VelocityConduit; the POSIX twin of run.ps1, which runs the same checks in the same order.
# Run from anywhere:  bash tools/check/run.sh
#
# 1.  mvn -o clean package                         (must build)
# 2.  compile ALL sources against Adventure 5.2.0   (catches removed/changed Adventure API at compile time)
# 3.  compile the check programs (every *.java next to this script)
# 4.  the pure logic checks, no proxy: M1Check .. M20HistoryCheck (every *Check.java here; the run refuses to start
#     when a check file is missing from the list below, so the two runners cannot drift apart again)
# 4b. web-validation-runtime.cjs: the real page script (web/js) in jsdom                        (optional: node + jsdom)
# 4c. web-browser-acceptance.cjs, web-m15-acceptance.cjs, web-m16-acceptance.cjs:
#     the real Weditor page in Chromium against the dev mock server, with axe-core (optional: node + playwright + axe-core)
#     web-relay-acceptance.cjs (M26): the real page through the local relay against the plugin's web server with no
#     listener (optional: node + playwright + ws)
#     wiki-site-acceptance.cjs (M28): the public Wiki built from the sources, in Chromium, and the relay's /wiki
# 5.  M1Runtime .. M7Runtime on Adventure 4.26.1
# 6.  M1Runtime .. M7Runtime on Adventure 5.2.0
# 7.  the plugin as built, with the checks of step 3, on the oldest and the newest Velocity it supports (3.3.0, 4.3.1):
#     every pure and runtime check again with that Velocity's API and what it brings (Adventure, Guava ...) instead
#     of pom.xml's; the sources are also compiled against the newest. Velocity 4.x's API is Java 25 bytecode, so that
#     half needs JDK 25: on an older JDK it prints SKIP (CI sets VC_REQUIRE_NEWEST_VELOCITY=1 to fail instead)
#
# Needs: JDK 21 (25 for all of step 7) and Maven on PATH. The first run also needs internet to fetch Adventure 5.2.0,
# the Velocity APIs of step 7 and, when absent from the local Maven repository, Maven Dependency Plugin 3.11.0 (step 1
# runs offline: build once online, for example with "mvn clean package", to fill the cache). The optional Node checks
# print SKIP when their tools are missing; CI sets VC_REQUIRE_NODE_CHECKS=1 to turn a SKIP into a failure. Prints "ALL CHECKS PASSED" on success and exits
# non-zero on the first failure.
set -euo pipefail

project="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
if [ ! -f "$project/pom.xml" ]; then
   echo "Maven project root not found at $project" >&2
   exit 1
fi

work="${TMPDIR:-/tmp}/vcfork-check"
# Step 7. Velocity 3.3.0 was only ever published as a snapshot.
velocity_oldest="3.3.0-SNAPSHOT"
velocity_newest="4.3.1"
# The Java version velocity_newest's API is compiled for (Velocity 4.x: 25); the plugin itself stays on Java 17.
velocity_newest_java=25
adv="$work/adventure-5.2.0"
mkdir -p "$work" "$adv"

adv_modules=(adventure-api adventure-key adventure-text-minimessage adventure-text-serializer-legacy
   adventure-text-serializer-commons adventure-text-serializer-plain adventure-text-serializer-json
   adventure-text-serializer-gson)
# One curl for every missing jar, so the downloads share one connection; a busy mirror or proxy (HTTP 429) is retried.
downloads=()
for module in "${adv_modules[@]}"; do
   jar="$adv/$module-5.2.0.jar"
   [ -s "$jar" ] || downloads+=(-o "$jar" "https://repo1.maven.org/maven2/net/kyori/$module/5.2.0/$module-5.2.0.jar")
done
if [ "${#downloads[@]}" -gt 0 ]; then
   if ! curl -fsSL --retry 8 --retry-delay 10 --retry-all-errors "${downloads[@]}"; then
      find "$adv" -name '*.jar' -size 0 -delete
      echo "FAILED: downloading Adventure 5.2.0 from repo1.maven.org" >&2
      exit 1
   fi
fi

step() { printf '\n=== %s\n' "$1"; }
fail() { printf 'FAILED: %s\n' "$1" >&2; exit 1; }

cd "$project"

step "1. mvn -o clean package"
mvn -o -q clean package || fail "maven build"
# This helper goal belongs to Maven Dependency Plugin, which may not be cached; allow it to resolve once online.
mvn -q org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath \
   -DincludeScope=compile "-Dmdep.outputFile=$work/cp.txt" || fail "dependency:build-classpath"

IFS=':' read -r -a entries <<< "$(tr -d '\n' < "$work/cp.txt")"
without=""
for entry in "${entries[@]}"; do
   case "$(basename "$entry")" in
      adventure-*) ;;
      *) without="${without:+$without:}$entry" ;;
   esac
done
adventure5=""
for jar in "$adv"/*.jar; do
   adventure5="${adventure5:+$adventure5:}$jar"
done
cp4="$(cat "$work/cp.txt"):$project/target/classes"
cp5="$without:$adventure5:$project/target/classes"

step "2. compile all sources against Adventure 5.2.0"
out5="$work/out-adv5"
rm -rf "$out5"; mkdir -p "$out5"
find src/main/java -name '*.java' > "$work/sources.txt"
javac -encoding UTF-8 -proc:none -nowarn -cp "$without:$adventure5" -d "$out5" @"$work/sources.txt" \
   || fail "sources do not compile against Adventure 5.2.0"
echo ok

step "3. compile the check programs"
out_checks="$work/out-checks"
rm -rf "$out_checks"; mkdir -p "$out_checks"
javac -encoding UTF-8 -proc:none -nowarn -cp "$cp4" -d "$out_checks" tools/check/*.java \
   || fail "check programs do not compile"

step "4. pure logic checks"
# The same list, in the same order, as run.ps1.
pure_checks=(
   M1Check M2Check M3Check M4Check M5Check M6Check M6bCheck M7Check DebugLogCheck StartupConsoleCheck M8aCheck
   M8a2Check M8aQaCheck M8bCheck M8cCheck M8dCheck M8eCheck M8fCheck M8gCheck M8hCheck M9aCheck M9bCheck M9cCheck
   M9dCheck YamlSourcePatcherCheck M10aCheck M10bCheck M10cCheck M10dCheck M10eCheck M10fCheck M10gCheck M10hCheck
   M10iCheck M11aCheck M11bCheck M11cCheck M12aCheck M12bCheck M12cCheck M12dCheck M13FormatDetectionCheck
   M13ConfigsCheck M13I18nWikiCheck M13GateBCheck M13F2Check M13F3Check M13F4Check M13F4StepCheck M13F4SubCheck
   M13F4WebCheck M13F5Check M13F6Check M13F7Check M13F8Check M13F9Check M14FlowMapCheck M15dCheck M15aCheck
   M15bCheck M15cCheck M15d6Check M15c5Check M16aCheck M16bCheck M16cGoldenCheck M16cCheck M16dCheck
   M16DependencyCheck M16VocabularyCheck M17ReferenceCheck M17FCheck M17GCheck M17ICheck M18LimitsCheck M20HistoryCheck
   DefaultsFormatCheck ConnectAnywhereCheck ToggleBackupCheck RelayTunnelCheck ConfigMigrationCheck InjectionGuardCheck
)
for file in "$project"/tools/check/*Check.java; do
   name="$(basename "$file" .java)"
   [[ " ${pure_checks[*]} " == *" $name "* ]] || fail "$name is not in the check list of run.sh (and run.ps1)"
done
for check in "${pure_checks[@]}"; do
   echo "-- $check"
   java -cp "$cp4:$out_checks" "$check" || fail "$check"
done

# A Node check prints SKIP and exits 0 when its tools are missing. CI sets VC_REQUIRE_NODE_CHECKS=1: then a skip fails.
node_check() {
   local name="$1"; shift
   local log="$work/node-check.log"
   node "$@" 2>&1 | tee "$log"
   local code=${PIPESTATUS[0]}
   [ "$code" -eq 0 ] || fail "$name"
   if [ "${VC_REQUIRE_NODE_CHECKS:-}" = "1" ] && grep -q '^SKIP' "$log"; then
      fail "$name was skipped, but VC_REQUIRE_NODE_CHECKS=1"
   fi
}

step "4b. web runtime validation check (optional: node + jsdom)"
# Drives the real page script (web/js/*.js, in index.html order) in jsdom to prove per-field mapping at runtime. Optional tooling: with no node or no
# jsdom the harness prints SKIP and exits 0, so the Java-only path is never blocked (and no dependency is added).
if command -v node >/dev/null 2>&1; then
   node_check "web validation runtime check" "$project/tools/check/web-validation-runtime.cjs"
elif [ "${VC_REQUIRE_NODE_CHECKS:-}" = "1" ]; then
   fail "node is not on PATH, but VC_REQUIRE_NODE_CHECKS=1"
else
   echo "SKIP web validation runtime check: node not on PATH"
fi

step "4c. real-browser acceptance (optional: node + playwright + axe-core)"
# Drives the real Weditor page in Chromium against the dev mock server. Optional tooling: with no node, playwright or
# Chromium each harness prints SKIP and exits 0. It does not replace a run against the real plugin on a Velocity proxy.
if command -v node >/dev/null 2>&1; then
   node_check "browser acceptance" "$project/tools/check/web-browser-acceptance.cjs"
   node_check "M15 browser acceptance" "$project/tools/check/web-m15-acceptance.cjs"
   node_check "M16 browser acceptance" "$project/tools/check/web-m16-acceptance.cjs"
   # M26: the plugin side runs from the compiled checks (RelayTunnelCheck host mode)
   VC_RELAY_JAVA_CP="$cp4:$out_checks" node_check "relay acceptance" "$project/tools/check/web-relay-acceptance.cjs"
   # M28: the public Wiki, built from the sources and opened in Chromium; the relay's /wiki leads to it
   node_check "wiki site acceptance" "$project/tools/check/wiki-site-acceptance.cjs"
elif [ "${VC_REQUIRE_NODE_CHECKS:-}" = "1" ]; then
   fail "node is not on PATH, but VC_REQUIRE_NODE_CHECKS=1"
else
   echo "SKIP browser acceptance: node not on PATH"
fi

step "5. runtime checks on Adventure 4.26.1"
for check in M1Runtime M2Runtime M3Runtime M4Runtime M5Runtime M6Runtime M6bRuntime M7Runtime; do
   echo "-- $check"
   java --add-opens java.base/java.lang=ALL-UNNAMED -cp "$cp4:$out_checks" "$check" || fail "$check on 4.26.1"
done

step "6. runtime checks on Adventure 5.2.0"
for check in M1Runtime M2Runtime M3Runtime M4Runtime M5Runtime M6Runtime M6bRuntime M7Runtime; do
   echo "-- $check"
   java --add-opens java.base/java.lang=ALL-UNNAMED -cp "$cp5:$out_checks" "$check" || fail "$check on 5.2.0"
done

# The released jar is built once, against pom.xml's Velocity, and runs on every supported one: a class, method or
# field the plugin links to that the oldest lacks or the newest changed fails here, not on a server.
java_feature="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java\.specification\.version = //p' | cut -d. -f1)"
for velocity in "$velocity_oldest" "$velocity_newest"; do
   step "7. the built plugin on Velocity $velocity"
   if [ "$velocity" = "$velocity_newest" ] && [ "${java_feature:-0}" -lt "$velocity_newest_java" ]; then
      [ "${VC_REQUIRE_NEWEST_VELOCITY:-}" = "1" ] \
         && fail "Velocity $velocity needs Java $velocity_newest_java, this is Java $java_feature (VC_REQUIRE_NEWEST_VELOCITY=1)"
      echo "SKIP Velocity $velocity: its API needs Java $velocity_newest_java, this is Java $java_feature"
      continue
   fi
   mvn -q "-Dvelocity.version=$velocity" org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath \
      -DincludeScope=compile "-Dmdep.outputFile=$work/cp-velocity.txt" || fail "dependency:build-classpath for Velocity $velocity"
   cpv="$(tr -d '\n' < "$work/cp-velocity.txt")"
   if [ "$velocity" = "$velocity_newest" ]; then
      out_v="$work/out-velocity"
      rm -rf "$out_v"; mkdir -p "$out_v"
      javac -encoding UTF-8 -proc:none -nowarn -cp "$cpv" -d "$out_v" @"$work/sources.txt" \
         || fail "sources do not compile against Velocity $velocity"
   fi
   for check in "${pure_checks[@]}" M1Runtime M2Runtime M3Runtime M4Runtime M5Runtime M6Runtime M6bRuntime M7Runtime; do
      echo "-- $check"
      java --add-opens java.base/java.lang=ALL-UNNAMED -cp "$cpv:$project/target/classes:$out_checks" "$check" \
         || fail "$check on Velocity $velocity"
   done
done

printf '\nALL CHECKS PASSED\n'
