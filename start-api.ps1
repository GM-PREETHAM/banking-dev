$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$env:POSTGRES_PASSWORD=((Get-Content .env | Where-Object { $_ -match '^POSTGRES_PASSWORD=' }) -split '=',2)[1]
$env:AROHA_KEY=((Get-Content .env | Where-Object { $_ -match '^AROHA_KEY=' }) -split '=',2)[1]
$java=(Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-21*')[0].FullName
& "$java\bin\java.exe" "-Daroha.demoContacts=true" -jar backend/target/aroha-ledger.jar --spring.profiles.active=local







