# Mod-set sync: fingerprint, handshake, policy and download

Everything here is Arbor's own design. It lets a client see, at join time, whether its client mods are the
ones the server expects, and (with the player's confirmation) fetch the server's set. Other tools that read or
write these formats (the pack tool in Arborworks/pack, for example) follow this document.

Status: **format version 1** (`arbor-fp1`, `arbor-modset 1`). A change that alters any value in the test vectors
below is a new version, never an edit of this one.

## 1. Terms

- **Client set**: the mod jars a server expects a client to run. On a server it is the `client-mods/` folder next
  to `mods/` (a server owner drops the jars there). On a client it is the game's `mods/` folder.
- **Entry**: one jar of a set, reduced to `(id, version, sha256)`.
  - `id`, `version`: from the jar's `arbor-mod.properties` (docs/mod-metadata.md). A jar without a descriptor,
    or whose descriptor has no `version`, uses `version = unknown`; a jar without a descriptor uses
    `id = ~<file name without ".jar">` (the leading `~` cannot clash with a real id, which is `[a-z0-9_-]{1,64}`).
  - `sha256`: lower-case hex SHA-256 of the jar file's bytes.
- Two entries with the same `id` in one set: the first jar by file name wins (the same rule the loader applies),
  the later one is left out of the set.

## 2. Fingerprint (`arbor-fp1`)

A 12-character code that means "same jars". Players compare it by eye; the handshake compares it by value.

1. Build one line per entry: `<id> <version> <sha256>` (single spaces, no trailing space).
2. Sort the entries as **tuples** `(id, version, sha256)`, each compared as UTF-8 bytes (not the joined
   strings; the two orders agree for valid ids and versions, but implementations must sort tuples).
3. `text = "arbor-fp1"` followed by `"\n" + line` for every entry in order. No trailing newline. An empty set
   is exactly `arbor-fp1`.
4. `fingerprint = hex(sha256(utf8(text)))[0:12]`, lower case.

What is *not* in v1: file names, file sizes, mod settings (config values are per machine today; a later
algorithm version, identified by a different prefix, may add shared settings), and anything outside the client
set (server-only mods never change the code).

The prefix is part of the hash on purpose: a future `arbor-fp2` can never collide with a v1 code.

### Test vectors

Sha256 values below are of the ASCII strings shown (not files), so every language can reproduce them.

| Name | sha256 input | sha256 |
|------|--------------|--------|
| A1 | `alpha 1.0.0` | `0a9273e2489a1b7e0f4ec336d8d1238459a2f6f21f5463ddfba4e181c8e85245` |
| A2 | `alpha 1.1.0` | `dffeecb8ccdf19bede4a2468e6b6860044971fdc7151baa23a2093cd521f2b1b` |
| B | `beta 2.0` | `6a09c4555b6122ccae7d392f2a903ef12b565aa52cb8728c864d041a23152b1e` |
| L | `loose` | `b5e0eee6e28efca6d6ad05d7b8a94631576037ec9e5ff6d305fe89faa0e1032e` |

| Set (entries as `id version sha`) | fingerprint |
|-----------------------------------|-------------|
| empty | `90a65eb4909e` |
| `alpha 1.0.0 <A1>` | `a18462c129c7` |
| `beta 2.0 <B>`, `alpha 1.0.0 <A1>` (given in this order; sorted before hashing) | `0c79a628acde` |
| `alpha 1.1.0 <A2>` | `4875c995b0fa` |
| `beta 2.0 <B>`, `~loose-jar unknown <L>`, `alpha 1.0.0 <A1>` | `dca927328f92` |

The text hashed for the third row is (`\n` shown as line breaks):

```
arbor-fp1
alpha 1.0.0 0a9273e2489a1b7e0f4ec336d8d1238459a2f6f21f5463ddfba4e181c8e85245
beta 2.0 6a09c4555b6122ccae7d392f2a903ef12b565aa52cb8728c864d041a23152b1e
```

A reference in Python (the implementation and `./check.sh` agree with it):

```python
import hashlib
def fingerprint(entries):                      # entries: (id, version, sha256) tuples
    text = "arbor-fp1" + "".join("\n%s %s %s" % e for e in sorted(entries))
    return hashlib.sha256(text.encode()).hexdigest()[:12]
```

## 3. Handshake: channel `arbor/modset`

The existing `arbor/hello` message (a comma-separated list of mod ids) is **unchanged**, so older peers behave as
before. After a hello exchange, a peer that speaks this protocol uses one more channel, `arbor/modset`. A peer that
does not know the channel ignores it (the existing "nobody listens on" path), which is how old clients and old
servers keep working.

Messages are UTF-8 text, one record per line, `\n` separated, fields separated by single spaces. Unknown record
kinds and unknown trailing fields are ignored (this is the extension point).

### Server to client (sent right after the server's hello)

```
arbor-modset 1
fp <fingerprint>
policy <allow|warn|require>
http <base-url>                       (optional: the server's own download endpoint)
mod <id> <version> <sha256> <size> [<url>]
```

- `fp` is the fingerprint of the server's client set; `mod` lines are its entries (at most 512; size is the jar's
  byte size; `url` is an optional per-mod mirror, percent-encoded so it has no spaces).
- `http`, when present, is the base of the server's endpoint (section 5).
- A message over 1 MiB is dropped by the transport (the existing limit to a client).

### Client to server (sent after the client received the server's message)

```
arbor-modset 1
fp <fingerprint>
mod <id> <version> <sha256>
```

The client lists its own entries (section 1). The transport limit to the server is 32,767 bytes, so a client with
more than 150 entries sends `fp` and `truncated` (no `mod` lines); the server then knows only whether the codes
are equal.

### What each side does

- Equal fingerprints: status **same**. Nothing else is shown or logged beyond one line.
- Otherwise the receiver computes the diff, matching entries by `id`:

| Section | Meaning | Server's view | Client's view |
|---------|---------|---------------|---------------|
| same | id, version and sha256 equal | | |
| different | id present on both, version or sha256 differs | the client has another build | the client has another build |
| missing | the server has it, the client does not | the client lacks it | needed |
| extra | the client has it, the server does not | the client has more | not on the server |

`different` is split in the UI into "other version" (versions differ) and "same version, other file" (only the
hash differs; the dangerous case of a rebuild that kept its version number).

### Policy

Set by the server owner in `config/arbor-modsync.properties` (`policy=allow|warn|require`, default `warn`;
`grace-seconds=<0..3600>`, default 10; an unknown word falls back to `warn` with a log line).

- `allow`: the check runs and is logged; the client is not told anything is wrong.
- `warn`: the client sees the diff and the one-click fix; it may play anyway.
- `require`: a client whose set has any *missing* or *different* entry is removed with a readable message after a
  short grace period (so it can open the fix screen); *extra* mods never block. A client that never answers
  `arbor/modset` (an older Arbor) is removed under `require` with a message naming the Arbor version it needs.
  Vanilla clients (no Arbor hello at all) are not affected by this policy; whether they may join at all is the
  server's existing business.

![A client whose set differs, removed by policy require, with the diff in the message](media/modsync-require-kick.png)

## 4. Applying a different set on the client

One mechanism serves the in-game fix and the pack tool's update (Arborworks/pack `docs/pack-format.md`): both stage
into the game directory (next to `mods/`) and write the same plan; whoever applies it follows the same rules. A
client never changes `mods/` while the game runs.

**Staging.** `mods-staged/<fingerprint>/` holds the downloaded jars, named `<id>-<version>.jar`, and `plan.json`.
Each jar is downloaded to a temp file in that folder, its sha256 (and size, when known) is checked against the
server's message **before** it is kept (a mismatch deletes the temp file and stops), then renamed into place. A jar
already staged with the right hash is skipped (resumable). `<fingerprint>` is the code of the **target** set.

**`plan.json`** (format `arbor-plan/1`), written atomically (temp file and rename) after every jar is staged:

```json
{"format": "arbor-plan/1", "pack": "", "version": "", "fingerprint": "0c79a628acde", "match_exactly": false,
 "add": [{"id": "alpha", "version": "1.0.0", "sha256": "0a92...5245", "file": "alpha-1.0.0.jar"}],
 "move_aside": ["alpha-0.9.jar"]}
```

`add`: jars to copy from the stage into `mods/`. `move_aside`: file names in `mods/` to move out of the way: the old
build of every id in `add`, and (only when `match_exactly` is true, the player's choice) every extra jar.
`pack` and `version` are the pack's, empty when the plan comes from a server's message.

**Pending slot.** `mods-staged/pending.json`, `{"format": "arbor-pending/1", "fingerprint": "<code>"}`, names the stage
to apply at the next launch. One slot, newest wins. A tool that applies a stage itself (the pack tool, with the game
closed) does not need it.

**Applying** (Arbor does it in the agent's premain, before any mod loads; the pack tool follows the same steps):

1. Re-hash every file named in `add`; any mismatch or missing file stops with nothing changed.
2. Copy the whole `mods/` folder to `mods-backup/<yyyyMMdd-HHmmss>/` (the newest five sets are kept).
3. Move the `move_aside` files to `mods-disabled/<same stamp>/`. Nothing is ever deleted.
4. Copy the `add` files into `mods/`, then check every one is in place (and, with `match_exactly`, that the set's
   fingerprint equals the plan's).
5. Any failure in steps 3 or 4 restores `mods/` from the backup and reports the reason.
6. Arbor then writes `mods-staged/applied.json`: `{"fingerprint", "stamp", "backup", "status": "probation"}`, and
   removes `pending.json`.

**Rollback.** The status becomes `confirmed` when the client reaches its title screen with the new set. If the next
launch finds `probation` (the game never got that far: a crash, or the player killed it), premain restores the
backup (the current `mods/` jars are moved to `mods-disabled/<stamp>-failed/`, the backup's jars copied back) and
sets the status to `rolled-back`; the Mods screen says so.

Mods are code. The screen says so: only match servers you trust.

### The screens

When the server's set differs, the client prints one chat line, and the Mods screen shows the status and a button.
The match screen lists what differs in plain words, says mods are code, and downloads on one click:

![The chat line a joining player sees when the server's mods differ](media/modsync-chat-hint.png)

![The Mods screen with a mod set status line and the match button](media/modsync-mods-screen-differs.png)

![The match screen: missing, different (same version, other file) and extra, with the option to move extra mods aside](media/modsync-match-screen.png)

![After the click: the jars are downloaded and staged, nothing changed yet](media/modsync-staged.png)

After the next launch the client matches (`same mods`), and the Mods screen says so:

![The Mods screen after the relaunch: same mods as the server](media/modsync-mods-screen-matches.png)

## 5. Server download endpoint

An optional small HTTP server (`modsync.http-port` > 0) serves exactly the client set:

- `GET /modset.txt`: the server's message of section 3. Its `http` line is `:<port>` (the host the player joined,
  that port) or an absolute `http(s)://` base.
- `GET /mods/<sha256>.jar`: a jar of the set by hash. Any other path, or a hash not in the current set, is 404.
  No directory listing, no path is ever built from request text.

The pack-file `url` per mod (section 3) is an alternative or mirror; clients try the mirror first when present and
fall back to the endpoint, verifying the hash either way. Configuration, in `config/arbor-modsync.properties`:
`http-port` (0 or absent: off), `http-bind` (default `0.0.0.0`), `http-public` (the `http` line to send: a URL or
`:port`), and `url.<id>=<https url>` per mod. Each client address gets 60 requests a minute (then `429`).

### Taking the set from a pack file

Instead of the `client-mods/` folder, the server can take its client set from an [Arborworks/pack](https://github.com/Arborworks/pack)
pack (`docs/pack-format.md` there). In `config/arbor-modsync.properties`:

| Key | Meaning |
|-----|---------|
| `pack-file` | Path (from the server folder) to `arbor-pack.json`. The lock is `arbor-pack.lock.json` next to it, or `pack-lock`. The jars are the lock's `file` paths, relative to the pack folder. |
| `pack-feed` | An `http(s)` URL of a published `latest.json` (format `arbor-feed/1`) instead. Its mods carry the download urls (relative ones are resolved against the feed's address); the server hosts no jars, clients download from those urls. Re-read every 10 minutes; a feed that fails keeps its last good set. |

Everything is verified before it is used, and a mismatch refuses the **whole** pack (one log line with the reason, and the
set falls back to `client-mods/`; `/arbor fingerprint` says `pack refused: ...`): the lock must be for the same pack and
version as the pack file and list the same mod versions (a stale lock); every jar must exist inside the pack folder, match the
lock's size and sha256 (a rebuilt jar that kept its version is caught here) and say the same id and version in its own
descriptor; and the set's `arbor-fp1` code must equal the lock's `client_fingerprint` (the feed's `fingerprint`). The per-mod
`url` of the pack file (or lock) becomes the mirror carried in the `mod` lines. With `http-port` set, the endpoint serves the
pack's jars by hash like any other set.

### From the title screen

A player removed by `policy=require` need not rejoin first: the server's message is kept after leaving, so the Mods button on the
title screen shows the same "Match the server's mods..." button. If the match screen is open when the connection drops, the
download keeps running and finishes safely (the screen refresh is skipped once it is no longer current); the result is on the
Mods screen as "staged".

![The Mods screen from the title screen after the kick](media/modsync-title-mods-screen.png)
![The match screen opened from the title screen](media/modsync-title-match-screen.png)

## 6. Commands and log lines

- `/arbor fingerprint` (server console and operators): prints the fingerprint of the server's client set, the
  number of jars and the policy. On a client the same code is logged at start and shown on the Mods screen.
- Start-up line, both sides: `modsync: client set fp <code> (<n> mod(s) in client-mods/), policy <policy>`
  (a client says `this client's set` and `mods/`).
- On join, the server logs `modsync: <player>: <diff summary> (fp <theirs>, server <ours>); policy <policy>` and the
  client logs `modsync: server mod set fp <theirs>, this client fp <ours>, policy <policy>: <diff summary>`. The
  summary is `same mods` or the non-empty parts of `missing a, b; different c; extra d` (six ids, then `and N more`).
