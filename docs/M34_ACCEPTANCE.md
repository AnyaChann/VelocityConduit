# M34c acceptance: the bad day

Each row of section 6 of [M34_POLISH_SCOPE.md](M34_POLISH_SCOPE.md) was provoked on a real Velocity 3.5.1 (Java 25, a
Windows console) with the plugin as built, on 2026-12-21, and what was printed was read. "Fixed" rows have a check:
`M34cFailureCheck` (pure) or the real-proxy runs written here.

| Failure | What was printed | Result |
|---|---|---|
| `config.yaml` does not parse | Before: the migration note twice, eight lines of parser text, "it is used as it is", and the web editor "Disabled in config.yaml". Now: one error, `config.yaml: cannot be read (while parsing a flow sequence, line 1, column 11); the built-in defaults are used until it is fixed, and the file is left as it is. Fix it, then run /vc reload`, and the web editor line says it is off because the file cannot be read. The file is byte for byte as it was. | Fixed. `M34cFailureCheck` |
| A setting of the wrong type | `invalid 'editor.web.port' 'lots'; using the default 38123 (allowed 1-65535)`; `'editor.web.mode' '7' is not a way to open Weditor (relay, local); using relay`; `invalid 'state.prune-after' 'banana' (write a number with a unit: ...)`. Each names the key, the value and what is used or allowed. | Accepted. (`prune-after` is an error, so a reload keeps the old settings, and says so.) |
| The editor's port is busy | `Web editor could not bind 127.0.0.1:38123` in the log, and in the console `port 38123 on 127.0.0.1 is already used by another program: stop it, or change editor.web.port in config.yaml`. `weditor status` says NOT STARTED. The proxy keeps running. | Accepted |
| The relay is unreachable | Within a second: `Could not open Weditor through the relay: the relay http://127.0.0.1:1 did not answer: check that this proxy can reach it, then try again` and `To open it on this machine's port instead: velocityconduit weditor mode local`. No retry loop. | Accepted |
| A file in `commands/` that is not YAML, is empty, has a byte-order mark, or is `.txt` | The broken file: `ERROR commands/broken.yml: failed to read (YAML syntax error?): while parsing a flow sequence, line 1, column 14`; the rest loaded. An empty file and a `.txt` are ignored. A file with a byte-order mark loads. | Accepted |
| Two files define one command | `ERROR commands/b.yml > dup: duplicate command name (already defined in commands/a.yml)`; the first (sorted by file name) won. | Accepted |
| A command name that Velocity or another plugin has | Before: nothing, and the other command was replaced; a reload then unregistered it, so it stayed gone until a restart. Now: `WARN Registration: /server is already a command of Velocity or another plugin; the definition here replaces it until the proxy restarts. Rename it to keep the other one.`, also for an alias. `vc` and `velocityconduit` are refused with their own error (already so). | Fixed. `M34cFailureCheck` (the text); the behaviour was read on the proxy |
| A definition refers to an integration that is not installed | Covered by M16 and M33: one warning at load, nothing per run. Not repeated here. | Accepted |
| A reload while players use a command | Before: every command was unregistered and then registered again, so a command typed in between was "unknown". Now a command that is still defined is registered over the old one, and only the ones that are gone are unregistered. On the proxy: after a reload that dropped `bar` and its alias `baz`, both answered "This command does not exist" and `foo` still answered. | Fixed (read on the proxy) |
| A second copy of the jar in `plugins/` | Velocity itself: `Refusing to load plugin at path plugins\velocity-conduit-copy.jar since we already loaded a plugin with the same ID velocityconduit from plugins\velocity-conduit-1.8.1.jar`. The plugin loads once. | Accepted |
| A read-only disk at save time | Not provoked end to end (the confirm token is one-time and needs a console that can read it back). `M12aCheck` covers a write that throws: the draft is kept and the reply names the file. | Accepted, covered by existing checks |
| An integration throws repeatedly | M16: switched off after errors, said once, `integrations check` turns it on. Covered by `M16bCheck`. | Accepted |
| Downgrading | `state.json` that an older version cannot read is moved aside as `state.json.corrupt-<time>`, not overwritten (read in `JsonStateStore`). `config.yaml` keys the older version does not know are reported once and ignored. | Written in the Wiki (overview, "Updating, going back, removing") |
| Uninstalling | Nothing is removed. | Written in the Wiki, with the list of what stays |

Also found on the way: the editor's flow preview printed `usage: //name` when the file wrote the command with its
leading slash (the usual way). It prints `usage: /name` now (`M8fCheck`).

Not fixed, noted for M34b: the console shows the editor's diff of a long message in full; a Windows console that is not
UTF-8 prints diacritics and box characters as `?` (the plugin's own text is ASCII in English; the Vietnamese text and
the user's own messages are not).
