Novrin Kids for Windows __TAG__

## How to install

1. Download `NovrinKids-Windows-__TAG__.zip` below and extract it to your Downloads folder (right-click, Extract All).
2. Open PowerShell as Administrator (Start, type PowerShell, right-click, Run as administrator).
3. Go to the extracted folder and run the one line (use your child's Windows account name and the 8-digit setup code from Novrin Parent):

```powershell
cd "$env:USERPROFILE\Downloads\NovrinKids-Windows-__TAG__"
powershell -ExecutionPolicy Bypass -File .\Install-NovrinKids.ps1 -ChildUser childname -EnrolCode "1234 5678"
```

The script checks every file against the `SHA256SUMS.txt` inside the zip before it installs anything.
The `SHA256SUMS.txt` attached to this release lists the SHA-256 of the zip and of `install.ps1`.

Full guide: https://github.com/efunnuga-bamidele/novrin-kids/blob/main/docs/WINDOWS_INSTALL.md

This build is not code-signed yet, so Windows may show a warning; see the guide.

### If the child has no Windows account yet

If `Get-LocalUser | Select-Object Name, FullName, Enabled` shows no account for the child (only your own administrator account), let the installer create a **Standard** account. Run `install.ps1` directly, in the same administrator PowerShell window; it asks for the child's new password (nothing shows while you type):

```powershell
Set-ExecutionPolicy -Scope Process Bypass -Force
.\Install-NovrinKids.ps1 -ChildUser childname -ChildPassword (Read-Host -AsSecureString 'Password for childname') -EnrolCode "1234 5678"
```

- Replace `childname` with a short name without spaces, and `1234 5678` with the setup code from Novrin Parent (codes expire; make a new one if it is refused).
- An account name with a space must be in quotes: `-ChildUser "First Last"`.
- Give your own administrator account a password only adults know (`net user <YourAccount> *`), or the child can sign in to it and avoid the controls.
- Then sign out and let the child sign in to their new account; the Novrin tray icon appears there.

New in this version: Novrin Study for Windows. The child opens it from the Novrin tray icon (right-click, **Study**);
lessons appear once the parent approves them in Novrin Parent.

Laptops on this version or later update themselves from verified releases (see "Automatic updates" in the guide).
A laptop installed with an older version needs this installer run once more to get automatic updates.
