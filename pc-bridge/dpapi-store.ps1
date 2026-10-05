param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('read', 'write')]
    [string]$Mode,

    [Parameter(Mandatory = $true, Position = 1)]
    [string]$Path
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security.Cryptography.ProtectedData
[Console]::InputEncoding = [System.Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

$scope = [System.Security.Cryptography.DataProtectionScope]::CurrentUser

if ($Mode -eq 'write') {
    $plainText = [Console]::In.ReadToEnd()
    $plainBytes = [System.Text.Encoding]::UTF8.GetBytes($plainText)
    $protectedBytes = [System.Security.Cryptography.ProtectedData]::Protect($plainBytes, $null, $scope)
    $protectedValue = 'DPAPI2:' + [Convert]::ToBase64String($protectedBytes)
    $parent = [System.IO.Path]::GetDirectoryName($Path)
    [System.IO.Directory]::CreateDirectory($parent) | Out-Null
    $temporaryPath = "$Path.tmp"
    [System.IO.File]::WriteAllText($temporaryPath, $protectedValue, [System.Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temporaryPath -Destination $Path -Force
    exit 0
}

if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
    exit 1
}

$protectedValue = [System.IO.File]::ReadAllText($Path).Trim()
if ($protectedValue.StartsWith('DPAPI2:')) {
    $protectedBytes = [Convert]::FromBase64String($protectedValue.Substring(7))
    $plainBytes = [System.Security.Cryptography.ProtectedData]::Unprotect($protectedBytes, $null, $scope)
    $plainText = [System.Text.Encoding]::UTF8.GetString($plainBytes)
}
else {
    # Backward compatibility with the prior ConvertFrom-SecureString hex format.
    $protectedBytes = [Convert]::FromHexString($protectedValue)
    $plainBytes = [System.Security.Cryptography.ProtectedData]::Unprotect($protectedBytes, $null, $scope)
    $plainText = [System.Text.Encoding]::Unicode.GetString($plainBytes)
}
Write-Output -NoEnumerate $plainText
