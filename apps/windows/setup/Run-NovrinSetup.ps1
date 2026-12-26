#Requires -Version 5.1
<#
.SYNOPSIS
    Run by NovrinSetup.exe (hidden): runs Install-NovrinKids.ps1 from the files the setup extracted, writes everything it
    prints to a log file, and writes the result (OK, or the installer's plain-English error message) to a result file.

.DESCRIPTION
    Parents never run this themselves. It is not part of the release zip; it ships inside NovrinSetup.exe only.

    A new child account's password never appears on a command line (other programs can read command lines): the setup
    writes it to a file in a folder only Administrators and SYSTEM can open, this script reads it, deletes the file at
    once, and hands the password to Install-NovrinKids.ps1 in memory as a SecureString.

.PARAMETER PayloadDir
    Folder holding the release files (Install-NovrinKids.ps1, install.ps1, SHA256SUMS.txt, agent, tray, study).

.PARAMETER ChildUser
    Windows account name of the child.

.PARAMETER EnrolCode
    The 8-digit setup code from Novrin Parent.

.PARAMETER ChildPasswordFile
    For a new child account only: a UTF-8 file holding the new account's password (one line). Deleted after reading.

.PARAMETER SecretsFile
    For CI and testing only: passed to Install-NovrinKids.ps1 instead of a setup code.

.PARAMETER LogFile
    Where to write everything the installer prints.

.PARAMETER ResultFile
    Where to write "OK" or the error message (UTF-8).
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [ValidateNotNullOrEmpty()] [string] $PayloadDir,
    [Parameter(Mandatory = $true)] [ValidateNotNullOrEmpty()] [string] $ChildUser,
    [string] $EnrolCode,
    [string] $ChildPasswordFile,
    [string] $SecretsFile,
    [Parameter(Mandatory = $true)] [ValidateNotNullOrEmpty()] [string] $LogFile,
    [Parameter(Mandatory = $true)] [ValidateNotNullOrEmpty()] [string] $ResultFile
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Write-Result([string] $Text) {
    [System.IO.File]::WriteAllText($ResultFile, $Text, (New-Object System.Text.UTF8Encoding $true))
}

try {
    $installArgs = @{ ChildUser = $ChildUser }
    if ($EnrolCode) { $installArgs['EnrolCode'] = $EnrolCode }
    if ($SecretsFile) { $installArgs['SecretsFile'] = $SecretsFile }
    if ($ChildPasswordFile) {
        try {
            $text = [System.IO.File]::ReadAllText($ChildPasswordFile, [System.Text.Encoding]::UTF8)
        }
        finally {
            Remove-Item -LiteralPath $ChildPasswordFile -Force -ErrorAction SilentlyContinue
        }
        if ($text.EndsWith("`r`n")) { $text = $text.Substring(0, $text.Length - 2) }
        if ($text.Length -eq 0) { throw 'The new account needs a password.' }
        $secure = New-Object System.Security.SecureString
        foreach ($c in $text.ToCharArray()) { $secure.AppendChar($c) }
        $secure.MakeReadOnly()
        $text = $null
        $installArgs['ChildPassword'] = $secure
    }
    & (Join-Path $PayloadDir 'Install-NovrinKids.ps1') @installArgs *>&1 |
        ForEach-Object { "$_" } | Out-File -LiteralPath $LogFile -Encoding utf8 -Append
    Write-Result 'OK'
    exit 0
}
catch {
    $message = $_.Exception.Message
    "ERROR: $message" | Out-File -LiteralPath $LogFile -Encoding utf8 -Append
    "$($_.ScriptStackTrace)" | Out-File -LiteralPath $LogFile -Encoding utf8 -Append
    Write-Result $message
    exit 1
}
