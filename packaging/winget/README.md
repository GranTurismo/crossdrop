# winget (Windows Package Manager)

Goal: `winget install CrossDrop.CrossDrop` (or `winget install crossdrop`) installs and later upgrades the per-user MSI
from the GitHub release. Package identifier `CrossDrop.CrossDrop`, publisher `CrossDrop` (the MSI's Manufacturer).

## The first version (by hand, once)

`manifests/c/CrossDrop/CrossDrop/0.14.1/` holds the three manifests for 0.14.1, laid out the way
[microsoft/winget-pkgs](https://github.com/microsoft/winget-pkgs) wants them. They pass the 1.28.0 JSON schemas.
The product code and the rest of the installer details were read from the MSI with `komac analyse`. The MSI calls
itself 1.14.1 (Windows Installer needs a 1.x version), so the manifest maps that with `AppsAndFeaturesEntries.DisplayVersion`.

Submitting them opens a pull request in microsoft/winget-pkgs from the account's fork:

```sh
GITHUB_TOKEN=<token with public_repo> komac submit --yes packaging/winget/manifests/c/CrossDrop/CrossDrop/0.14.1
```

The first time an account contributes there, Microsoft's bot asks it to accept their Contributor License Agreement
in a comment on the pull request (`@microsoft-github-policy-service agree`). Their validation pipeline then installs
the MSI in a sandbox, and a moderator merges it, usually within a few days.

## Every later version (automatic)

`release.yml` → **winget** job: after the GitHub release exists, Komac (pinned version, checksum-checked) runs
`komac update CrossDrop.CrossDrop --version <v> --urls <the release's MSI> --submit`. It reads the new product code from
the MSI and opens the pull request itself. It needs the **`WINGET_TOKEN`** secret, a *classic* GitHub token with the
`public_repo` scope (Komac forks winget-pkgs into that account; fine-grained tokens can't open pull requests on other
people's repositories). Without the secret, or before the first version is accepted, the job ends with a notice and the
release goes on.

**Bump `APP_VERSION` for every Windows release** (AGENTS.md): winget and Windows Installer both need the version to go up.
