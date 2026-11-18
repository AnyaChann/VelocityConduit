# M12d — Hardening and Verification

**Status:** Implementation/integration complete; **QA in progress**. The project owner reports 100% pass for the full regression suite on merged main revision `22efa503` (2026-10-29), including the foreign-actor restore-code and Boolean/ARIA regressions. Rerun the suite, updated runtime harness, and Maven build against the exact versioned beta.5 candidate. CTE-94’s DOM fix is integrated. A review corrected the generic `el()` helper so only real HTML Boolean attributes use presence/absence semantics, while ARIA booleans retain literal true/false values. The web runtime harness covers both. A QA review also found that `confirmBackupRestore` consumed a pending Weditor code before checking whether the caller was the initiating admin or console; the follow-up fix is commit `57b354f`, with a regression in `M12cCheck`. The section 4 procedure has live-proxy evidence for criterion 9’s post-write reload rollback, but broader real-browser and real-proxy acceptance remains open.

**Scope:** [`docs/M12_BACKUP_RESTORE_SCOPE.md`](M12_BACKUP_RESTORE_SCOPE.md) sections 4, 5 and 8, plus the M12d slice
in section 6 (retention/pruning interactions, renamed and deleted sources, concurrency/stale state, error paths,
compatibility tests, docs, and verification).
**Reuses:** the shared `BackupService` and `ManagedFileWriter`. M12d adds **no** production behavior and no second
writer, validator or path resolver; it is verification plus the integration fixes described below.

## 1. Integration fixes

M12b (Chat browser) and M12c (Weditor browser) were developed on sibling branches off M12a. Each changed
`tools/check/run.sh` and `tools/check/run.ps1` to register only its own check, so merging them naively left one of the
M12 check suites out of the regression runner — a real gap, because the "full regression script" would silently stop
covering Chat or Weditor. The integrated revision:

- merges M12a + M12b + M12c onto one branch;
- resolves the `run.sh` / `run.ps1` conflicts so the pure-logic step runs **M12aCheck, M12bCheck, M12cCheck and
  M12dCheck** together;
- reconciles the `docs/development/MILESTONES.md` M12 rows so the status reflects all completed slices.

The M12d integration pass initially required the runner-registration fix described above. A subsequent security review found one additional production issue in WebServer.confirmBackupRestore: a wrong admin could consume another admin’s pending one-time restore code before being rejected. The follow-up checks the caller first and removes the code atomically only after the caller is authorized; M12cCheck now verifies that the owner can still restore after a foreign attempt and that the spent code is rejected on replay. This follow-up has not yet been rerun through the full regression suite.

## 2. What `M12dCheck` adds

`M12dCheck` is pure logic (no proxy, no browser) and targets the interactions the M12a/b/c suites leave open. It runs
through the real `ManagedFileWriter` and `BackupService`:

- **Retention / pruning boundaries.** `sanitizeKeepBackups` for `0`, negative, `1`, `100` and `101`; per-target pruning
  keeps exactly `max-per-file` and never touches a neighbouring target, including names that are prefixes of each other
  (`a.yml`, `ab.yml`) or differ only by extension (`a.yml`, `a.yaml`). Restoring one target does not disturb another
  target's history.
- **Renamed and deleted sources.** A source renamed through the real writer leaves its old-name snapshots; restoring
  one previews as a *recreate*, is **refused as a duplicate** while the renamed file still defines the same name, and
  recreates the original file byte-for-byte once the renamed file is removed. `.yaml` targets restore the same way. A
  leftover snapshot whose recorded name is not a valid source name is never listed.
- **Concurrency and stale state.** A target deleted after review fails **stale** (`409`) instead of silently
  recreating; a snapshot removed after review is refused as stale with nothing written; an ordinary save is refused
  while a restore is mid-write (`already in progress`) and the restore still completes.
- **Error paths and unselectable entries.** A target name longer than the allowed bound is ignored; a snapshot whose
  current target is a symlink is listed as unavailable and cannot be restored; a symlinked `commands/` directory yields
  no backups; a browse-only actor can list an empty history.
- **Manual and built-in default sources (criterion 12).** A hand-authored (never editor-managed) source and the bundled
  built-in default `commands/default.yaml` are snapshotted, listed, previewed and restored through the shared
  `BackupService` and `ManagedFileWriter`, byte-for-byte, both as an overwrite and as a recreate after deletion.
  Restoring never grants editor ownership, and the existing policy that renaming or deleting a manual/default source
  requires explicit confirmation still applies before and after a restore.
- **Compatibility of the exact bytes.** CRLF line endings, comments and unknown fields survive a restore
  byte-for-byte; a `commands:`-wrapped source validates in context and restores exactly.

## 3. Verification evidence

Run from the repository root (JDK 21 and Maven on `PATH`):

```text
bash tools/check/run.sh
```

The runner builds the project, compiles every check, runs `M1Check`–`M12dCheck` as pure logic, and runs the runtime
checks on Adventure 4.26.1 and 5.2.0. On the pre-follow-up integrated revision 75f34fc the M12 suites report:

```text
M12aCheck   94 passed, 0 failed
M12bCheck   80 passed, 0 failed
M12cCheck   38 passed, 0 failed
M12dCheck   59 passed, 0 failed
ALL CHECKS PASSED
```

**Follow-up status:** those counts predate the foreign-actor code-consumption fix. The current revision adds the M12cCheck regression for foreign attempt → owner restore → replay refused; rerun the complete regression script before treating that current revision as test-passed.

The M12a/b/c suites prove the shared service and both frontends; `M12dCheck` proves the hardening matrix above. These
are loopback/pure-logic checks. QA remains in progress. The section 4 live procedure additionally verifies one
post-write rollback scenario on a real proxy; broader real-proxy and real-browser acceptance is still required before
treating M12 as production-verified.

## 4. Criterion 9: the post-write reload rollback is live-reachable

CTE-89 QA could not reach the post-write reload-rejection rollback with a real file on the live proxy, because for the
restored file the restore validator (`DraftValidator`) and the live reload (`CommandsManager#reload`) apply the same
whole-configuration rules: a snapshot that would make the reload fail is refused *before* any write ("validation
failed; nothing was written"). CTE-93 asked whether that rollback needs a live-reachable trigger or is test-only.

**Decision (CTE-93): the post-write rollback is reachable from a real file on a live Velocity proxy. It is not
test-only, and the pre-write validation was not weakened to reach it.** The reachable trigger is a *loader-only* error
that `DraftValidator` does not model, not a bad snapshot.

### Why a loader-only error reaches the post-write branch

`DraftValidator` validates the draft against the **in-memory** sources — `ConfigManager#getSources()` /
`getTriggerSources()` / `getChainSettings()`, i.e. the last successful load (`VelocityConduit` wires the
`DraftValidator.Context` supplier this way). `CommandsManager#reload` re-reads **disk**, `config.yaml` included. Any
error that exists on disk but not in the in-memory context therefore passes the validator and fails the live reload
*after* the write, which is exactly the post-write branch in `ManagedFileWriter#save` / `createFile`:

- a `commands/*.yaml` or `triggers/*.yaml` source present on disk that is not in the in-memory context (planted or
  corrupted after the last load) and that the loader rejects — a YAML syntax error, or a duplicate definition it
  introduces; or
- a broken `config.yaml`, which `DraftValidator` never reads at all.

Neither case is a race that requires timing: the extra/broken file simply exists before the restore is confirmed. This
is a normal whole-configuration rule the loader owns and the per-file validator cannot see.

### Repeatable live procedure

Run against the release build on a private port (JDK 21 and Maven on `PATH`); replace the port and opaque id tokens with
the ones your run prints.

1. Build and start a Velocity proxy with the plugin, e.g. `mvn -o -q clean package -DskipTests`, copy
   `target/velocity-conduit-*.jar` into `plugins/`, and run `java -jar velocity.jar` from the proxy directory
   (its console reads commands on stdin). Wait for `Done (`.
2. Create a real snapshot through the production writer: `velocityconduit editor set command alert message seed-one`,
   then confirm the printed token with `velocityconduit editor confirm <token>`. This writes `commands/default.yaml`
   and a `commands/.editor-backups/default.yaml.<stamp>.bak`. Record the live file:
   `sha256sum plugins/velocityconduit/commands/default.yaml`.
3. Plant the loader-only error so it is on disk but not in the in-memory context. Either:
   - (a) `printf 'commands:\n  zzbroken:\n    message: [oops\n' > plugins/velocityconduit/commands/zz-broken.yaml`; or
   - (b) append an unterminated flow sequence to `plugins/velocityconduit/config.yaml`, e.g.
     `printf '\nbroken: [unterminated\n' >> plugins/velocityconduit/config.yaml`.
4. Prove the loader alone rejects it: `velocityconduit reload` prints
   `Reload aborted: 1 error(s) found. Kept the N command(s) ... that were already loaded.` This is the same reload the
   writer calls, and it did **not** change the in-memory context.
5. Restore the snapshot: `velocityconduit editor backups commands`, then
   `velocityconduit editor backups snapshots command default.yaml`, then `velocityconduit editor backups restore <id>`,
   then confirm the two printed stages (`velocityconduit editor backups confirm <stage-1>`, then `<stage-2>`).
6. Verify the post-write rollback:
   - the console prints `Restore refused (500): the reload rejected the draft; the previous file was restored`;
   - `sha256sum plugins/velocityconduit/commands/default.yaml` is **unchanged** from step 2;
   - the selected snapshot and the new pre-restore recovery backup are both still present in `.editor-backups/`.

The failure text matters: this is the **post-write** branch (`the reload rejected the draft; the previous file was
restored`), not the pre-write validator (`validation failed; nothing was written`). Both are criterion 9; the first
clause (invalid snapshot) is refused pre-write and leaves the file unchanged, and the second clause (rejected reload)
writes, reloads, and rolls back.

### Observed evidence on `release/beta.5-prep` @ `7377c5e` (1.2.0-beta.4 jar)

Live Velocity proxy 3.4.0 on `127.0.0.1:26193`. Seeded snapshot id `a57f9934cfccfdc06ec1418a5b4059da`
(`default.yaml.20261027T042049197.bak`, 3297 bytes); live target SHA-256
`d66f24801f69f9afa2f169b4936597f8b99b061731d0bf595adf01cb6f4fa2ec`.

- Trigger (b), broken `config.yaml`: `velocityconduit reload` →
  `Reload aborted: 1 error(s) found` (`config.yaml: failed to read (YAML syntax error?)`). Restore confirm →
  `Restore refused (500): the reload rejected the draft; the previous file was restored`; target SHA-256 unchanged.
- Trigger (a), planted `commands/zz-broken.yaml` (not in the in-memory context): `velocityconduit reload` →
  `Reload aborted: 1 error(s) found` (`commands/zz-broken.yaml: failed to read (YAML syntax error?)`). Restore confirm →
  `Restore refused (500): the reload rejected the draft; the previous file was restored`; target SHA-256 unchanged; the
  selected snapshot `default.yaml.20261027T042049197.bak` and a new recovery backup `default.yaml.20261027T042232169.bak`
  were both retained.

Both runs reached the post-write branch with a real file on the live proxy, so criterion 9's rejected-reload rollback is
**live-verified**, not test-only. `M12aCheck`'s forced-`Reloader` section remains the deterministic regression for the
same branch.

## 5. QA handoff after CTE-94

The CTE-94 change is present on release/beta.5-prep: false is omitted for actual HTML Boolean attributes such as disabled, so an editable admin sees an enabled Restore this backup button while browse-only and non-accepted snapshots remain disabled. A subsequent follow-up ensures the same helper serializes ARIA boolean values as explicit strings rather than empty attributes; new assertions cover disabled false/true and aria-hidden/aria-expanded true/false. The supplied QA run reported the previous web runtime harness at 39 passed, 0 failed, and a populated Weditor restore reached the console-confirm stage and completed. That 39/0 result predates the additional ARIA assertions and does not verify the latest source.

A focused helper smoke test extracted the current `el()` helper from `app.js` and evaluated it against a minimal DOM shim; **7/7** assertions passed: `disabled=false` is omitted, `disabled=true` is present, `aria-disabled=false` stays the literal string, `aria-hidden=true` and `aria-expanded=false` remain explicit, and Restore is enabled only when the actor can edit and the snapshot is accepted. This did **not** launch Chromium or jsdom. It is only a helper-level check, not the repository's full web runtime harness or full regression script, and it does not close the outstanding app-level and live-proxy QA.

The remaining live-run assertions when QA stopped were: compare the active target bytes to the selected snapshot, compare the generated recovery backup byte-for-byte to the pre-restore contents, then replay the same one-time restore code and verify rejection without changing the target. Those exact post-restore/replay results have not been recorded in the handoff. M12cCheck covers byte-exact restore, recovery-backup existence, and replay refusal in a loopback test; that does not substitute for recording the live assertions.

The foreign-actor restore-code fix and the HTML/ARIA boolean follow-up both need the full regression script and current web runtime harness rerun on the latest branch head. Do not mark M12 QA complete until that run and the remaining live byte/replay checks have recorded results.


## 6. Follow-up from live Weditor QA — 2026-10-27

The live proxy reported two UI/editor issues without a runtime behavior regression:

The first compilation attempt exposed a build integration issue: BoostedYAML 1.3.1 shades SnakeYAML Engine under `dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2`, rather than exposing `org.snakeyaml.engine.v2` as a compile-time package. `YamlSourcePatcher` now imports BoostedYAML's existing relocated copy instead of adding a second, unshaded engine dependency. The fix is in commit `4dad0c1`; the full Maven build still needs to be rerun by the project owner.

- A first scalar edit to a valid YAML file caused BoostedYAML's whole-document dump to normalize unrelated indentation, quote style, and block sequences. EditorService now retains the original source text with each draft and uses YamlSourcePatcher for scalar-only changes. The patcher checks that mapping/sequence shape and key order are unchanged, changes only differing single-line scalar tokens, reparses the result, and requires its node tree to match the serialized draft before passing the bytes to the usual validator/writer. Unsupported or structural edits retain the existing serializer fallback, so formatting can still change when adding/removing/reordering YAML structure.
- Clicking the current Commands/Triggers kind while Backups was visible returned early without closing the overlay. The navigation handler now closes that overlay for the active kind and rejects stale callbacks from earlier navigation intents. Help also closes Backups via the normal cleanup path. Recovery controls now have the same subtle press/hover transitions as the rest of the editor, with a reduced-motion override.

Regression checks have been added to YamlSourcePatcherCheck, the Java check runner, and the jsdom web runtime harness for the active-kind/Backups case. These additions have **not yet been executed** in a full build or jsdom run in this environment; re-run bash tools/check/run.sh (with Maven/JDK 21) and the web runtime harness, then recheck the same edits and rapid tab switching on a real proxy/browser before closing QA.
