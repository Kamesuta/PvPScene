# Paper E2E harness

`highlight-paper.sh` prepares and, when explicitly enabled, drives the console
side of the highlight E2E flow. It never changes inputs; a successful run adds
`<input>_highlight` through the plugin itself. The script defaults to a
non-mutating preflight.

## Confirmed environment facts

- `run/start_tmux.sh` uses tmux session `mc-dev`.
- The current Paper log reached `Done` and loaded AdvancedReplay and PvPScene.
- `Kamesuta` was the last observed online player, so it is the first watcher to
  try. Confirm it is still connected before running.
- The server is on port `25564`, with `online-mode=true` and RCON disabled.
- minecraftclientmcp is installed, but its configured endpoint is
  `127.0.0.1:25565`; its read probe failed because this server uses `25564`.
  It cannot currently be used as the watcher/controller without reconfiguration.
- There is no repository Mineflayer harness. Do not add one or use credentials:
  joining this `online-mode=true` server would require an explicitly authorised
  Microsoft-authenticated account and a client configured for port `25564`.
- Paper must run on **Java 25 or newer**: the installed ProtocolLib build uses
  class-file version 69. Both launchers reject older JVMs. Set
  `PVPSCENE_JAVA=/absolute/path/to/java` to choose a Java 25+ executable;
  otherwise they prefer Homebrew's `/opt/homebrew/opt/openjdk/bin/java` and
  then `java` on `PATH`.

## Final E2E procedure

1. Start/attach the server if necessary: `cd run && ./start_tmux.sh`.
2. Connect a real, OP Java client to `localhost:25564` and verify its in-game
   name (use `Kamesuta` if it is that existing client). Keep it connected for
   the whole test.
3. Check the safe preflight:

   ```sh
   ./e2e/highlight-paper.sh --input pvp_sample1 --watcher Kamesuta
   ```

4. Run the workflow once (it refuses to overwrite an existing output):

   ```sh
   ./e2e/highlight-paper.sh --run --input pvp_sample1 --watcher Kamesuta
   ```

   This injects, through the `mc-dev` console:

   ```text
   pvpscene highlight create pvp_sample1
   pvpscene highlight status pvp_sample1  # polled until COMPLETED
   pvpscene play start pvp_sample1_highlight Kamesuta
   pvpscene play status Kamesuta
   pvpscene play stop Kamesuta
   pvpscene play status Kamesuta
   ```

5. Inspect the reported `/private/tmp/pvpscene-e2e/*.log`. Expected evidence is
   `COMPLETED`, then a `PLAYING` status for the watcher, then the no-session
   status after stop. Also inspect the connected client to confirm camera view
   and restoration.

If the output ID already exists, choose a different untouched input replay or
perform the E2E in a disposable server copy; do not delete or overwrite a
replay in the shared `run` directory.
