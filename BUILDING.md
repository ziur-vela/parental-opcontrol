# Building Parental OpControl

You only need this page to change the code. To run your own server, follow [Install on your own server](README.md#install-on-your-own-server).

## Server and tests

You need the .NET 10 SDK. The server and the tests build on Linux, macOS or Windows.

```bash
dotnet restore
dotnet build
dotnet test
```

On Linux or macOS, add `-p:EnableWindowsTargeting=true` if the Windows projects do not build.

To build the server image: `docker build -t parental-opcontrol:dev .`

## Android app

You need Docker. The script builds a container with the Android tools, runs the tests and creates the signed APK in `android/dist`:

```bash
./android/build.sh
```

The first run creates a signing key in the folder set by `OC_SECRETS_DIR`. Keep that key private and back it up: Android only accepts updates signed with the same key. The script also checks that the key is the official one, so with your own key set `OC_EXPECTED_CERT_SHA256` to its fingerprint.

## Windows client and installer

The installer uses WiX 5, which only runs on Windows. Use a separate build computer, never a monitored child device.

```powershell
# One-time setup: the script looks for the SDK and WiX in this folder
Invoke-WebRequest https://dot.net/v1/dotnet-install.ps1 -OutFile dotnet-install.ps1
.\dotnet-install.ps1 -Version 10.0.402 -InstallDir C:\BuildTools\opcontrol-parental\dotnet -NoPath
& C:\BuildTools\opcontrol-parental\dotnet\dotnet.exe tool install wix --tool-path C:\BuildTools\opcontrol-parental\tools --version 5.0.2
& C:\BuildTools\opcontrol-parental\tools\wix.exe extension add -g WixToolset.Util.wixext/5.0.2

# Client, helper, Luna, MSI and setup in one step
powershell -ExecutionPolicy Bypass -File installer\build-windows.ps1 -Version 0.0.1
```

The files land in `artifacts`: `OpControlParental-<version>.msi` and `OpControlParental-Setup-<version>.exe`. Signing is optional:

```powershell
powershell -ExecutionPolicy Bypass -File installer\sign.ps1 -CertificateThumbprint <thumbprint>
```

### Silent installation

```bat
msiexec /i OpControlParental.msi /qn SERVER=https://parental.example.com CODE=XXXXXXXXXX ACCOUNT=<child-windows-account>
OpControlParental-Setup-<version>.exe /S SERVER=https://parental.example.com CODE=XXXXXXXXXX ACCOUNT=<child-windows-account>
```

`CODE` is the one-time code from **Add device**. There is no default Windows account, so silent installations must pass `ACCOUNT`.

### How the client stores and updates itself

- The device credential is stored in `C:\ProgramData\OpControlParental\private\device.json`. Only SYSTEM and Administrators can read it; the program in the child's session reads `state.json` and never sees the credential.
- Upgrades keep that folder, so the device does not need to be added again.
- The server offers the installers found in its `data/releases` folder. A device downloads the file, checks its SHA-256 and installs it. If the new version does not report healthy within five minutes, the previous version is installed again.

## Database migrations

```bash
dotnet ef migrations add <Name> --project src/OpControl.Parental.Server --startup-project src/OpControl.Parental.Server --output-dir Data/Migrations
```

The server applies pending migrations when it starts.
