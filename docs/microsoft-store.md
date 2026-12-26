# Microsoft Store

`packaging/build-store-package.ps1` builds an `.msix` for x64 and ARM64 as part of the Installers workflow. The Store signs it, so no certificate is needed.

## Values to fill in

Set these in the repository under Settings, Secrets and variables, Actions, on the Variables tab. None of them is secret. The first three are on the Product identity page in Partner Center, once a name is reserved, and have to match it exactly.

| Variable | Value | Goes into the manifest as |
| --- | --- | --- |
| `STORE_NAME` | Package/Identity/Name | `Identity Name` |
| `STORE_PUBLISHER` | Package/Identity/Publisher, starting with `CN=` | `Identity Publisher` |
| `STORE_PUBLISHER_NAME` | Package/Properties/PublisherDisplayName | `PublisherDisplayName` |
| `STORE_APP_NAME` | The reserved app name. Only needed when it is not `PDF App` | `DisplayName` |

Without them the package gets a test identity, which the Store refuses.

## First submission

1. Reserve the app name in Partner Center and set the variables above.
2. Run the Build workflow with "Build the installers instead" ticked, and download `windows-x64` and `windows-arm64`.
3. Start a submission and upload both `.msix` files.
4. Fill in the listing: price, category, age rating, a description, at least one screenshot and the address of a privacy policy, which desktop apps always need.
5. When asked why the app uses `runFullTrust`: it is a desktop program that opens and saves the files the user picks.

For an update, raise `packageVersion` in `composeApp/build.gradle.kts` first.
