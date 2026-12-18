Set-Location -LiteralPath $PSScriptRoot
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javaw.exe' }
        elseif (Test-Path 'C:\Program Files\Java\jdk-25\bin\javaw.exe') { 'C:\Program Files\Java\jdk-25\bin\javaw.exe' }
        else { 'javaw.exe' }
if (!(Test-Path 'target/classes/Main.class') -or !(Test-Path 'target/dependency/postgresql-*.jar')) {
    throw 'Run mvn compile first'
}
Start-Process -FilePath $java -ArgumentList '-cp', 'target/classes;target/dependency/*', 'Main', '--background' -WorkingDirectory $PSScriptRoot -WindowStyle Hidden
