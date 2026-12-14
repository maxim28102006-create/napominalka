Set-Location -LiteralPath $PSScriptRoot
New-Item -ItemType Directory -Path out -Force | Out-Null
$jdk = 'C:\Program Files\Java\jdk-25\bin'
& (Join-Path $jdk 'javac.exe') -encoding UTF-8 -d out src/Main.java
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Start-Process -FilePath (Join-Path $jdk 'javaw.exe') -ArgumentList '-cp', 'out', 'Main', '--background' -WorkingDirectory $PSScriptRoot -WindowStyle Hidden
