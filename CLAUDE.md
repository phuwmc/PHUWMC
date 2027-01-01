# Rules for every change to PHUWMC Core

## How to work (owner's permanent instruction, 2 Jan 2027: plugin, Network Studio and website)
The full text is in the project doc `claude/PHUWMC-Permanent-development-instruction.md`. In short:
- Own the whole task: inspect, plan, build, fix, test, verify, finish. Don't stop at a plan, the easy parts or a first failed test, and
  don't ask whether to go on or for approval of ordinary technical and design decisions.
- Fix obvious problems on the way (dead buttons, wrong settings, broken configuration, errors). Don't rewrite unrelated working systems or
  build a second system that does the same.
- Keep what works: no lost settings, data or owner's content; safe migrations; no unnecessary dependencies.
- Never say something works that was not tested. Say what could not be tested, and why.
- Stop and ask only for: destructive or irreversible actions (deleting production data), missing access or information, a real personal or
  business choice without a sensible default, or a security, privacy or legal question.
- What the owner says for one piece of work (such as "don't push until the other chat is done") still counts.
- End with a short report: Completed, Fixes made, Verification, Outstanding.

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
