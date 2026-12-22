$ErrorActionPreference='Stop'
$bin=Join-Path $env:JAVA_HOME bin
$version='1.0.1'
$work="target/setup-$([guid]::NewGuid().ToString('N'))"
$resources="$work/resources"
New-Item $resources -ItemType Directory -Force | Out-Null
# Extend the JDK template so updates keep the existing per-user MSI identity.
& "$bin/jmod.exe" extract --dir "$work/jdk" "$env:JAVA_HOME/jmods/jdk.jpackage.jmod"
if ($LASTEXITCODE) {throw 'Cannot read jpackage templates'}
$template=Get-ChildItem "$work/jdk" -Recurse -Filter main.wxs | Select-Object -First 1
$xml=Get-Content $template.FullName -Raw
$anchor='<UIRef Id="JpUI"/>'
if (!$xml.Contains($anchor)) {throw 'Unsupported JDK template'}
$finish=@"
    <Property Id="WIXUI_EXITDIALOGOPTIONALTEXT" Value="Napominalka was installed successfully. Click Finish to open the app. You can also use the desktop shortcut." />
    <CustomAction Id="SetLauncher" Property="WixShellExecTarget" Value="[INSTALLDIR]Napominalka.exe" />
    <CustomAction Id="LaunchPlanner" BinaryKey="WixCA" DllEntry="WixShellExec" Impersonate="yes" Return="ignore" />
    <UI>
      <Publish Dialog="ExitDialog" Control="Finish" Event="DoAction" Value="SetLauncher" Order="1">NOT Installed AND NOT REMOVE</Publish>
      <Publish Dialog="ExitDialog" Control="Finish" Event="DoAction" Value="LaunchPlanner" Order="2">NOT Installed AND NOT REMOVE</Publish>
    </UI>
"@
[IO.File]::WriteAllText("$pwd/$resources/main.wxs",$xml.Replace($anchor,"$anchor`n$finish"))

$stage="target/package-$([guid]::NewGuid().ToString('N'))"
New-Item $stage -ItemType Directory | Out-Null
& "$bin/jar.exe" --create --file "$stage/Napominalka.jar" --main-class Main -C target/classes . planner.css dark.css
if ($LASTEXITCODE) {throw 'jar failed'}
Copy-Item target/dependency/javafx-*-win.jar,target/dependency/sqlite-jdbc-*.jar $stage
& "$bin/jpackage.exe" --type exe --jlink-options "--strip-debug --no-header-files --no-man-pages --exclude-files=glob:**/ucrtbase.dll" --name Napominalka --app-version $version --win-dir-chooser --resource-dir $resources --vendor 'Maxim Ivanov' --input $stage --dest target/release --main-jar Napominalka.jar --main-class Main --arguments '--gui' --java-options '-Dnapominalka.sqlite=true' --java-options '--enable-native-access=ALL-UNNAMED' --add-modules java.desktop,java.sql,java.prefs,java.logging,jdk.unsupported,jdk.unsupported.desktop,jdk.charsets,jdk.localedata,java.management,java.naming,java.scripting,java.xml --win-per-user-install --win-shortcut --win-menu --win-upgrade-uuid 427a22a3-5dcd-46a9-9804-b997c845b856
if ($LASTEXITCODE) {throw 'jpackage failed'}
