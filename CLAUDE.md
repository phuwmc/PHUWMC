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
   as a pre-release; more pushes for the same version update that release (and make it a pre-release again).
6. Approve a version only after reading "PASS n FAIL 0" in both the Build and the Network run of its last commit:
   `gh release edit v<version> --prerelease=false --latest`. The Network Studio offers approved versions to the owner's
   servers, so an approved version is one that may be installed. (A green Build run alone is not enough: its player
   test may fail without failing the run.)

`ChangelogTest` fails the build when the newest heading of `CHANGELOG.md` is not the version in `build.gradle.kts`.
The jar's name follows the version, so tell the owner to delete the old `phuwmc-core-*.jar` when updating.

## The server icon (owner's rule, 22 Dec 2026)
The default server icon is the owner's Nano Games cube (`src/main/resources/icons/server-icon.png`, clear background).
Never ship or write a PHUWMC logo into a server's files. An old PHUWMC logo found in `plugins/PHUWMC/icons/` is replaced
with the cube; a picture the owner put there is never touched.
