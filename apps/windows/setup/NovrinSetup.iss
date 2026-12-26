; NovrinSetup-Windows-<tag>.exe: the one-file Windows installer for parents (Inno Setup 6.3 or later).
;
; It carries exactly the files of the release zip (agent, tray, study, the install scripts and SHA256SUMS.txt),
; extracts them to Setup's own temporary folder, asks for the child's account and the setup code, and then runs the
; same Install-NovrinKids.ps1 the zip uses (it checks every file against SHA256SUMS.txt, then runs install.ps1).
; Nothing is installed by Setup itself, so there is no Setup uninstaller: uninstall.ps1 from the release zip removes
; Novrin (docs/WINDOWS_INSTALL.md, "Uninstall").
;
; Build (CI does this):  ISCC.exe /DPayloadDir=<publish folder> /DTag=v0.5.0 /DAppVersion=0.5.0 /O<out> NovrinSetup.iss
; Silent (CI only, existing account):  NovrinSetup-Windows-<tag>.exe /VERYSILENT /CHILD=<name> /CODE=<code>
;   (/SECRETSFILE=<path> instead of /CODE is for CI tests only, like install.ps1 -SecretsFile).

#ifndef PayloadDir
  #define PayloadDir "..\..\..\publish"
#endif
#ifndef Tag
  #define Tag "dev"
#endif
#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif

[Setup]
AppId={{B7F11B44-E174-4DCF-9F54-F450D232913F}
AppName=Novrin Kids
AppVersion={#AppVersion}
AppVerName=Novrin Kids {#Tag}
AppPublisher=Novrin Kids
VersionInfoVersion={#AppVersion}
VersionInfoProductName=Novrin Kids
VersionInfoDescription=Novrin Kids setup for Windows
CreateAppDir=no
Uninstallable=no
PrivilegesRequired=admin
ArchitecturesAllowed=x64os
ArchitecturesInstallIn64BitMode=x64os
MinVersion=10.0
CloseApplications=no
OutputBaseFilename=NovrinSetup-Windows-{#Tag}
SetupIconFile=..\src\Novrin.Tray\Assets\novrin-kids.ico
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern

[Messages]
ReadyLabel1=Setup is ready to install Novrin Kids on this laptop.
ReadyLabel2b=Click Install. It needs the internet and takes a minute or two.
InstallingLabel=Please wait while Novrin is set up on this laptop.

[Files]
Source: "{#PayloadDir}\*"; DestDir: "{tmp}\payload"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "Run-NovrinSetup.ps1"; DestDir: "{tmp}"; Flags: ignoreversion

[Code]
var
  AccountPage: TWizardPage;
  CodePage: TInputQueryWizardPage;
  ExistingRadio, NewRadio: TNewRadioButton;
  AccountList: TNewListBox;
  NameEdit: TNewEdit;
  PasswordEdit, ConfirmEdit: TPasswordEdit;
  ListNames, AllNames: TStringList;
  ChildName, SetupCode, SecretsParam, LogPath, FailureMessage: String;
  CreateAccount, InstallOK: Boolean;

{ Digits of a setup code; spaces and dashes are dropped. Any other character gives 'x' (never valid). }
function CleanCode(S: String): String;
var
  I: Integer;
begin
  Result := '';
  for I := 1 to Length(S) do
  begin
    if (S[I] >= '0') and (S[I] <= '9') then
      Result := Result + S[I]
    else if (S[I] <> ' ') and (S[I] <> '-') then
    begin
      Result := 'x';
      exit;
    end;
  end;
end;

function EndsWithText(S, Suffix: String): Boolean;
begin
  Result := (Length(S) >= Length(Suffix)) and (Copy(S, Length(S) - Length(Suffix) + 1, Length(Suffix)) = Suffix);
end;

{ Local accounts through WMI: every name goes into AllNames; enabled accounts that are not the person running Setup
  and not a built-in account (Administrator, Guest, DefaultAccount, WDAGUtilityAccount) go into the list. }
procedure LoadAccounts;
var
  Locator, Service, Users, User: Variant;
  I: Integer;
  Name, FullName, Sid, Me, Shown: String;
  Disabled: Boolean;
begin
  Me := Lowercase(GetUserNameString);
  try
    Locator := CreateOleObject('WbemScripting.SWbemLocator');
    Service := Locator.ConnectServer('.', 'root\CIMV2');
    Users := Service.ExecQuery('SELECT Name, FullName, Disabled, SID FROM Win32_UserAccount WHERE LocalAccount = TRUE');
    for I := 0 to Users.Count - 1 do
    begin
      User := Users.ItemIndex(I);
      Name := User.Name;
      AllNames.Add(Name);
      Sid := User.SID;
      Disabled := User.Disabled;
      if Disabled or (Lowercase(Name) = Me) then continue;
      if EndsWithText(Sid, '-500') or EndsWithText(Sid, '-501') or EndsWithText(Sid, '-503') or EndsWithText(Sid, '-504') then continue;
      FullName := '';
      if not VarIsNull(User.FullName) then FullName := User.FullName;
      Shown := Name;
      if (FullName <> '') and (Lowercase(FullName) <> Lowercase(Name)) then Shown := Name + '   (' + FullName + ')';
      ListNames.Add(Name);
      AccountList.Items.Add(Shown);
    end;
  except
    Log('Could not list the Windows accounts: ' + GetExceptionMessage);
  end;
end;

procedure UpdateAccountControls;
begin
  AccountList.Enabled := ExistingRadio.Checked;
  NameEdit.Enabled := NewRadio.Checked;
  PasswordEdit.Enabled := NewRadio.Checked;
  ConfirmEdit.Enabled := NewRadio.Checked;
end;

procedure AccountKindClick(Sender: TObject);
begin
  UpdateAccountControls;
end;

function AddLabel(Caption: String; Top, Left, Width: Integer): TNewStaticText;
begin
  Result := TNewStaticText.Create(AccountPage);
  Result.Parent := AccountPage.Surface;
  Result.Caption := Caption;
  Result.Top := Top;
  Result.Left := Left;
  Result.Width := Width;
  Result.WordWrap := True;
end;

procedure CreateAccountPage;
var
  Intro: TNewStaticText;
  EditLeft, Row: Integer;
begin
  AccountPage := CreateCustomPage(wpWelcome, 'Your child''s Windows account',
    'Novrin protects one Windows account: your child''s. It must be a Standard user, not an administrator.');
  Intro := AddLabel('Your own account (the one you are using now) needs a password only adults know, or your child ' +
    'could sign in to it instead.', 0, 0, AccountPage.SurfaceWidth);

  ExistingRadio := TNewRadioButton.Create(AccountPage);
  ExistingRadio.Parent := AccountPage.Surface;
  ExistingRadio.Caption := 'My child already has an account:';
  ExistingRadio.Top := Intro.Top + Intro.Height + ScaleY(6);
  ExistingRadio.Width := AccountPage.SurfaceWidth;
  ExistingRadio.OnClick := @AccountKindClick;

  AccountList := TNewListBox.Create(AccountPage);
  AccountList.Parent := AccountPage.Surface;
  AccountList.Top := ExistingRadio.Top + ExistingRadio.Height + ScaleY(2);
  AccountList.Left := ScaleX(16);
  AccountList.Width := AccountPage.SurfaceWidth - ScaleX(16);
  AccountList.Height := ScaleY(56);

  NewRadio := TNewRadioButton.Create(AccountPage);
  NewRadio.Parent := AccountPage.Surface;
  NewRadio.Caption := 'Create a new account for my child';
  NewRadio.Top := AccountList.Top + AccountList.Height + ScaleY(6);
  NewRadio.Width := AccountPage.SurfaceWidth;
  NewRadio.OnClick := @AccountKindClick;

  EditLeft := ScaleX(190);
  Row := NewRadio.Top + NewRadio.Height + ScaleY(4);
  AddLabel('Name (one word, e.g. tobi):', Row + ScaleY(3), ScaleX(16), EditLeft - ScaleX(20));
  NameEdit := TNewEdit.Create(AccountPage);
  NameEdit.Parent := AccountPage.Surface;
  NameEdit.Top := Row;
  NameEdit.Left := EditLeft;
  NameEdit.Width := AccountPage.SurfaceWidth - EditLeft;

  Row := Row + NameEdit.Height + ScaleY(3);
  AddLabel('Password for the child:', Row + ScaleY(3), ScaleX(16), EditLeft - ScaleX(20));
  PasswordEdit := TPasswordEdit.Create(AccountPage);
  PasswordEdit.Parent := AccountPage.Surface;
  PasswordEdit.Top := Row;
  PasswordEdit.Left := EditLeft;
  PasswordEdit.Width := AccountPage.SurfaceWidth - EditLeft;

  Row := Row + PasswordEdit.Height + ScaleY(3);
  AddLabel('Type the password again:', Row + ScaleY(3), ScaleX(16), EditLeft - ScaleX(20));
  ConfirmEdit := TPasswordEdit.Create(AccountPage);
  ConfirmEdit.Parent := AccountPage.Surface;
  ConfirmEdit.Top := Row;
  ConfirmEdit.Left := EditLeft;
  ConfirmEdit.Width := AccountPage.SurfaceWidth - EditLeft;

  LoadAccounts;
  if AccountList.Items.Count > 0 then
  begin
    ExistingRadio.Checked := True;
    AccountList.ItemIndex := 0;
  end
  else
    NewRadio.Checked := True;
  UpdateAccountControls;
end;

{ Why a new account name cannot be used, or '' when it can. }
function NameProblem(N: String): String;
var
  I: Integer;
begin
  Result := '';
  if N = '' then
    Result := 'Type a name for your child''s new account.'
  else if Pos(' ', N) > 0 then
    Result := 'Use one word without spaces for the account name, for example tobi or tobi_k.'
  else if Length(N) > 20 then
    Result := 'The account name can have at most 20 characters.'
  else if (N[1] = '-') or (N[Length(N)] = '.') then
    Result := 'The account name cannot start with - or end with a dot.'
  else if AllNames.IndexOf(N) >= 0 then
    Result := 'There is already an account called ' + N + '. Choose it in the list above instead, or pick another name.'
  else
    for I := 1 to Length(N) do
      if Pos(Copy(N, I, 1), '"/\[]:;|=,+*?<>@%') > 0 then
      begin
        Result := 'The account name cannot contain ' + Copy(N, I, 1) + '. Use letters and numbers, for example tobi.';
        exit;
      end;
end;

procedure InitializeWizard;
begin
  ListNames := TStringList.Create;
  AllNames := TStringList.Create;
  CreateAccountPage;
  CodePage := CreateInputQueryPage(AccountPage.ID, 'Setup code',
    'From Novrin Parent: Add a device > Windows.',
    'Type the 8-digit setup code Novrin Parent shows (spaces are fine). It works once, for 30 minutes, so get it ' +
    'just before you click Next. This laptop needs the internet while Novrin is set up.');
  CodePage.Add('Setup code (8 numbers):', False);
end;

function InitializeSetup: Boolean;
begin
  Result := True;
  if WizardSilent then
  begin
    ChildName := Trim(ExpandConstant('{param:CHILD|}'));
    SetupCode := CleanCode(ExpandConstant('{param:CODE|}'));
    SecretsParam := ExpandConstant('{param:SECRETSFILE|}');
    CreateAccount := False;
    if ChildName = '' then
    begin
      Log('Silent install needs /CHILD=<existing account name>.');
      Result := False;
    end
    else if (SecretsParam = '') and ((Length(SetupCode) <> 8) or (Pos('x', SetupCode) > 0)) then
    begin
      Log('Silent install needs /CODE=<8-digit setup code>.');
      Result := False;
    end;
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  Problem: String;
begin
  Result := True;
  if WizardSilent then exit;
  if CurPageID = AccountPage.ID then
  begin
    if ExistingRadio.Checked then
    begin
      if AccountList.ItemIndex < 0 then
        Problem := 'Click your child''s account in the list, or choose "Create a new account for my child".'
      else
      begin
        ChildName := ListNames.Strings[AccountList.ItemIndex];
        CreateAccount := False;
      end;
    end
    else
    begin
      Problem := NameProblem(Trim(NameEdit.Text));
      if Problem = '' then
      begin
        if PasswordEdit.Text = '' then
          Problem := 'Type a password for your child''s new account.'
        else if PasswordEdit.Text <> ConfirmEdit.Text then
          Problem := 'The two passwords are not the same. Type them again.';
      end;
      if Problem = '' then
      begin
        ChildName := Trim(NameEdit.Text);
        CreateAccount := True;
      end;
    end;
    if Problem <> '' then
    begin
      MsgBox(Problem, mbError, MB_OK);
      Result := False;
    end;
  end
  else if CurPageID = CodePage.ID then
  begin
    SetupCode := CleanCode(CodePage.Values[0]);
    if (Length(SetupCode) <> 8) or (Pos('x', SetupCode) > 0) then
    begin
      MsgBox('A setup code has 8 numbers, for example 1234 5678. Check it in Novrin Parent and type it again.', mbError, MB_OK);
      Result := False;
    end;
  end;
end;

{ Silent installs (CI) never show the account and code pages; they use /CHILD and /CODE. }
function ShouldSkipPage(PageID: Integer): Boolean;
begin
  Result := WizardSilent and ((PageID = AccountPage.ID) or (PageID = CodePage.ID));
end;

function UpdateReadyMemo(Space, NewLine, MemoUserInfoInfo, MemoDirInfo, MemoTypeInfo, MemoComponentsInfo,
  MemoGroupInfo, MemoTasksInfo: String): String;
begin
  if CreateAccount then
    Result := 'Child''s account:' + NewLine + Space + ChildName + ' (new Standard account)'
  else
    Result := 'Child''s account:' + NewLine + Space + ChildName;
  Result := Result + NewLine + NewLine + 'Setup code:' + NewLine + Space + Copy(SetupCode, 1, 4) + ' ' + Copy(SetupCode, 5, 4);
end;

function Quoted(S: String): String;
begin
  Result := '"' + S + '"';
end;

{ The new account's password goes to a file in a folder only Administrators and SYSTEM can open, never onto a
  command line. Run-NovrinSetup.ps1 reads it and deletes it at once. }
function WritePasswordFile(var PasswordFile: String): Boolean;
var
  Folder: String;
  Code: Integer;
  Lines: TArrayOfString;
begin
  Result := False;
  Folder := ExpandConstant('{tmp}\cred');
  if not ForceDirectories(Folder) then exit;
  if not Exec(ExpandConstant('{sys}\icacls.exe'), Quoted(Folder) + ' /inheritance:r /grant:r *S-1-5-18:(OI)(CI)F *S-1-5-32-544:(OI)(CI)F',
    '', SW_HIDE, ewWaitUntilTerminated, Code) or (Code <> 0) then exit;
  PasswordFile := Folder + '\p.txt';
  SetArrayLength(Lines, 1);
  Lines[0] := PasswordEdit.Text;
  Result := SaveStringsToUTF8File(PasswordFile, Lines, False);
  Lines[0] := '';
end;

function ReadResult(Path: String): String;
var
  Lines: TArrayOfString;
  I: Integer;
begin
  Result := '';
  if not LoadStringsFromFile(Path, Lines) then exit;
  for I := 0 to GetArrayLength(Lines) - 1 do
  begin
    if Result <> '' then Result := Result + #13#10;
    Result := Result + Lines[I];
  end;
  if (Length(Result) > 0) and (Ord(Result[1]) = $FEFF) then Delete(Result, 1, 1);
end;

procedure RunInstaller;
var
  Params, ResultPath, PasswordFile: String;
  Code: Integer;
begin
  InstallOK := False;
  LogPath := AddBackslash(GetTempDir) + 'NovrinSetup-' + GetDateTimeString('yyyymmdd-hhnnss', #0, #0) + '.log';
  ResultPath := ExpandConstant('{tmp}\result.txt');
  WizardForm.StatusLabel.Caption := 'Setting up Novrin for ' + ChildName + '. This takes a minute or two...';
  WizardForm.ProgressGauge.Style := npbstMarquee;

  Params := '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File ' + Quoted(ExpandConstant('{tmp}\Run-NovrinSetup.ps1')) +
    ' -PayloadDir ' + Quoted(ExpandConstant('{tmp}\payload')) + ' -ChildUser ' + Quoted(ChildName) +
    ' -LogFile ' + Quoted(LogPath) + ' -ResultFile ' + Quoted(ResultPath);
  if SetupCode <> '' then Params := Params + ' -EnrolCode ' + SetupCode;
  if SecretsParam <> '' then Params := Params + ' -SecretsFile ' + Quoted(SecretsParam);
  PasswordFile := '';
  if CreateAccount then
  begin
    if not WritePasswordFile(PasswordFile) then
    begin
      FailureMessage := 'Setup could not prepare the new account''s password safely. Nothing was installed. Run this setup again.';
      WizardForm.ProgressGauge.Style := npbstNormal;
      exit;
    end;
    Params := Params + ' -ChildPasswordFile ' + Quoted(PasswordFile);
  end;

  if not Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'), Params, ExpandConstant('{tmp}'), SW_HIDE,
    ewWaitUntilTerminated, Code) then
    FailureMessage := 'Setup could not start Windows PowerShell: ' + SysErrorMessage(Code)
  else if Code = 0 then
    InstallOK := True
  else
  begin
    FailureMessage := ReadResult(ResultPath);
    if FailureMessage = '' then FailureMessage := 'The installer stopped (code ' + IntToStr(Code) + ').';
  end;
  if (PasswordFile <> '') and FileExists(PasswordFile) then DeleteFile(PasswordFile);
  WizardForm.ProgressGauge.Style := npbstNormal;
  if InstallOK then
    Log('Novrin is installed for ' + ChildName + '. Log: ' + LogPath)
  else
    Log('Novrin was not installed: ' + FailureMessage + ' Log: ' + LogPath);
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssPostInstall then RunInstaller;
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if CurPageID = wpFinished then
  begin
    if InstallOK then
    begin
      WizardForm.FinishedHeadingLabel.Caption := 'Novrin is installed';
      WizardForm.FinishedLabel.Caption := 'Novrin is installed. Sign out, then let ' + ChildName + ' sign in.' + #13#10#13#10 +
        'Make sure your own account has a password only adults know.' + #13#10#13#10 + 'Details: ' + LogPath;
    end
    else
    begin
      WizardForm.FinishedHeadingLabel.Caption := 'Novrin was not installed';
      WizardForm.FinishedLabel.Caption := FailureMessage + #13#10#13#10 +
        'Fix this, then run this setup again (get a new setup code in Novrin Parent if it asks for one).' + #13#10#13#10 +
        'Details: ' + LogPath;
    end;
  end;
end;

function GetCustomSetupExitCode: Integer;
begin
  if InstallOK then Result := 0 else Result := 1;
end;
