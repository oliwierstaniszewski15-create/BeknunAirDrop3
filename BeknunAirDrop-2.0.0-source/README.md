# BeknunAirDrop 2.0.0

Paper 1.21.11 / Java 21.

## Build
Run `mvn clean package`. The output is `target/BeknunAirDrop.jar`.

## Install
1. Put the JAR in the server's `plugins` folder.
2. Start the server once.
3. Stand at the center of the area and run `/airdrop setspawn`.
4. Restart or reload the plugin configuration if you edited `config.yml`.

## Commands
- `/airdrop start`
- `/airdrop stop`
- `/airdrop setspawn`
- `/airdrop reload`

Permission: `beknunairdrop.admin` (default: op).

## Important notes
- Automatic schedule uses the server machine's local timezone.
- The configured reward weights total 100%; each chest rolls five independent rewards.
- Armor-set rewards give exactly one random armor piece.
- `BEKNUN BOOMROD` is currently a marked placeholder item. A real functional BoomRod requires a confirmed integration command or API from BeknunBoomRod; this project does not guess that command.
- Test on a staging server before using on a live world.
