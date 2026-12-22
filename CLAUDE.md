# Rules for every change to PHUWMC Core

## Versions and patch notes (owner's rule, 14 Dec 2026)
Every push that changes the plugin bumps its version and adds patch notes.

1. `git pull --rebase` first: other chats push to this branch too, and the version may have moved.
2. Bump `version` in `build.gradle.kts`:
   - fixes only: patch (1.1.0 -> 1.1.1)
   - anything added or changed for players or admins: minor (1.1.1 -> 1.2.0)
   - several pushes in a row for one feature may share one version: add to its notes instead of bumping again.
3. Add the notes at the top of `CHANGELOG.md` under `## <version> (<date>)`, in `### Added`, `### Changed` and `### Fixed`.
   One line per change, plain words for the owner and players, and the config file or command where it helps.
4. CI-only or test-only commits need no version bump.
5. The build makes a GitHub release `v<version>` for each version (title, patch notes from CHANGELOG.md, jar),
   once its checks pass; more pushes for the same version update that release.

`ChangelogTest` fails the build when the newest heading of `CHANGELOG.md` is not the version in `build.gradle.kts`.
The jar's name follows the version, so tell the owner to delete the old `phuwmc-core-*.jar` when updating.

## No PHUWMC logo on a server (owner's rule, 22 Dec 2026)
Never write a PHUWMC or Nano Games logo into a server's files: no default `server-icon.png`, nothing saved into
`plugins/PHUWMC/icons/`, and no update that replaces an icon. `motd.yml` ships with `icon: ""` (the server's own icon).
