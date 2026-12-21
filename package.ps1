$ErrorActionPreference='Stop'
$bin=Join-Path $env:JAVA_HOME bin
$stage="target/package-$([guid]::NewGuid().ToString('N'))"
New-Item $stage -ItemType Directory | Out-Null
& "$bin/jar.exe" --create --file "$stage/Napominalka.jar" --main-class Main -C target/classes . planner.css dark.css
if ($LASTEXITCODE) {throw 'jar failed'}
Copy-Item target/dependency/javafx-*-win.jar,target/dependency/sqlite-jdbc-*.jar $stage
& "$bin/jpackage.exe" --type exe --jlink-options "--strip-debug --no-header-files --no-man-pages --exclude-files=glob:**/ucrtbase.dll" --name Napominalka --app-version 1.0.0 --vendor 'Maxim Ivanov' --input $stage --dest target/release --main-jar Napominalka.jar --main-class Main --arguments '--gui' --java-options '-Dnapominalka.sqlite=true' --java-options '--enable-native-access=ALL-UNNAMED' --add-modules java.desktop,java.sql,java.prefs,java.logging,jdk.unsupported,jdk.unsupported.desktop,jdk.charsets,jdk.localedata,java.management,java.naming,java.scripting,java.xml --win-per-user-install --win-shortcut --win-menu --win-upgrade-uuid 427a22a3-5dcd-46a9-9804-b997c845b856
if ($LASTEXITCODE) {throw 'jpackage failed'}


