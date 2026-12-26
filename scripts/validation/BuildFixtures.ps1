#requires -Version 5.1
[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[string]$Sdk="$env:LOCALAPPDATA/Android/Sdk",
      [string]$BuildTools="36.0.0",[string]$Platform="android-37.0",[string]$Out='out/dev4-corpus')
$ErrorActionPreference='Stop'
$Out=[IO.Path]::GetFullPath($Out)
$work="$Out\source"
$bin="$Sdk/build-tools/$BuildTools"
$platformJar="$Sdk/platforms/$Platform/android.jar"
$env:JAVA_HOME=(Resolve-Path $Jdk).Path
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Save-FixtureText([string]$file,[string]$content) {
    [void][IO.Directory]::CreateDirectory((Split-Path $file))
    [IO.File]::WriteAllText($file,$content,[Text.UTF8Encoding]::new($false))
}
function Invoke-FixtureCompiler([string]$program,[string[]]$arguments) {
    & $program @arguments
    if($LASTEXITCODE){throw "Compilation failed in $program"}
}
function Add-FixtureEntry([string]$archive,[string]$name,[string]$source) {
    $z=[IO.Compression.ZipFile]::Open($archive,'Update')
    try {
        $item=[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,$source,$name)
        $item.LastWriteTime=[DateTimeOffset]::Parse('2025-01-01T00:00:00Z')
    } finally { $z.Dispose() }
}
if(Test-Path $work){throw 'Use a new fixture folder'}
Save-FixtureText "$work\res/values/strings.xml" @'
<resources>
  <string name="app_name">Orchid Sample</string>
  <string name="label_alias">@string/app_name</string>
  <string name="build_name">4.2.0</string>
  <string name="service_url">https://api.orchid.example.org/v1/profile</string>
  <string name="asset_host">cdn.orchid.example.net</string>
  <string name="notice">Café en été</string>
</resources>
'@
Save-FixtureText "$work\res/xml/network_rules.xml" @'
<network-security-config><base-config cleartextTrafficPermitted="false"/>
<domain-config cleartextTrafficPermitted="false"><domain includeSubdomains="true">auth.orchid.example.org</domain></domain-config>
</network-security-config>
'@
Save-FixtureText "$work\AndroidManifest.xml" @'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.orchid" android:versionCode="42" android:versionName="@string/build_name">
<uses-sdk android:minSdkVersion="24" android:targetSdkVersion="34"/>
<uses-permission android:name="android.permission.INTERNET"/>
<application android:label="@string/label_alias" android:networkSecurityConfig="@xml/network_rules" android:usesCleartextTraffic="false">
<activity android:name=".Orchid" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>
<service android:name=".Observer" android:exported="false"/></application></manifest>
'@
Save-FixtureText "$work\Orchid.java" @'
package org.example.orchid;
public final class Orchid extends android.app.Activity {
    public static String marker() { return "wss://chat.orchid.example.org/lobby"; }
    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        android.widget.TextView text=new android.widget.TextView(this);
        text.setText(marker()); setContentView(text);
    }
}
'@
Save-FixtureText "$work\Observer.java" @'
package org.example.orchid;
public class Observer extends android.app.Service {
    public android.os.IBinder onBind(android.content.Intent intent) { return null; }
}
'@
Save-FixtureText "$work\JavaSample.java" @'
package org.example;
public final class JavaSample {
    public static String address(){return "https://login.example.net/session";}
    public static void main(String[] args){System.out.println(address());}
}
'@
[void][IO.Directory]::CreateDirectory("$work\classes")
[void][IO.Directory]::CreateDirectory("$work\dex")
Invoke-FixtureCompiler "$bin/aapt2.exe" @('compile','--dir',"$work\res",'-o',"$work\res.zip")
Invoke-FixtureCompiler "$bin/aapt2.exe" @('link','-I',$platformJar,'--manifest',"$work\AndroidManifest.xml",'-o',"$Out\orchid.apk","$work\res.zip")
Invoke-FixtureCompiler "$Jdk/bin/javac.exe" @('--release','8','-classpath',$platformJar,'-d',"$work\classes","$work\Orchid.java","$work\Observer.java")
Invoke-FixtureCompiler "$Jdk/bin/java.exe" @('-cp',"$bin/lib/d8.jar",'com.android.tools.r8.D8','--min-api','24','--lib',$platformJar,'--output',"$work\dex","$work\classes/org/example/orchid/Orchid.class","$work\classes/org/example/orchid/Observer.class")
Add-FixtureEntry "$Out\orchid.apk" 'classes.dex' "$work\dex/classes.dex"
Save-FixtureText "$work\split.xml" @'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.orchid" split="config.es" android:versionCode="42"><application android:hasCode="false"/></manifest>
'@
Save-FixtureText "$work\local/res/values-es/strings.xml" '<resources><string name="app_name">Orquídea</string></resources>'
Invoke-FixtureCompiler "$bin/aapt2.exe" @('compile','--dir',"$work\local/res",'-o',"$work\locale.zip")
Invoke-FixtureCompiler "$bin/aapt2.exe" @('link','-I',$platformJar,'--manifest',"$work\split.xml",'-o',"$work\config.es.apk",'--no-resource-deduping','--no-resource-removal',"$work\locale.zip")
Save-FixtureText "$work\manifest.json" '{"package_name":"org.example.orchid","version_code":"42"}'
Add-FixtureEntry "$Out\orchid.xapk" 'base.apk' "$Out\orchid.apk"
Add-FixtureEntry "$Out\orchid.xapk" 'config.es.apk' "$work\config.es.apk"
Add-FixtureEntry "$Out\orchid.xapk" 'manifest.json' "$work\manifest.json"
Invoke-FixtureCompiler "$Jdk/bin/javac.exe" @('--release','21','-d',"$work\jvm","$work\JavaSample.java")
Invoke-FixtureCompiler "$Jdk/bin/jar.exe" @('--create','--file',"$Out\orchid.jar",'--date=2025-01-01T00:00:00Z','--main-class','org.example.JavaSample','-C',"$work\jvm",'.')
Save-FixtureText "$work\Orchid.cs" @'
using System;
using System.Net.Http;
using System.Reflection;
[assembly:AssemblyVersion("4.2.0.0")]
namespace Demo {
 public static class Orchid {
    [Obsolete("Offline test")] public static string Address(int stage) { return "https://api.orchid.example.org/v1/profile"; }
    public static Type NetworkMarker() { return typeof(HttpClient); }
    public static void Main() { Console.WriteLine("Orchid"); }
 }
}
'@
$csc="$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
Invoke-FixtureCompiler $csc @('/nologo','/target:library','/r:System.Net.Http.dll',"/out:$Out\Orchid.dll","$work\Orchid.cs")
Invoke-FixtureCompiler $csc @('/nologo','/target:exe','/r:System.Net.Http.dll',"/out:$Out\Orchid.exe","$work\Orchid.cs")
$vc=& "${env:ProgramFiles(x86)}/Microsoft Visual Studio/Installer/vswhere.exe" -latest -products '*' -property installationPath
if ($vc) {
    $tools=(Get-ChildItem "$vc/VC/Tools/MSVC" -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
    $tools="$tools/bin/Hostx64/x64"
    Save-FixtureText "$work\native.c" '__declspec(dllexport) const char* endpoint(void){return "https://native.example.net/api";}'
    Invoke-FixtureCompiler "$tools/cl.exe" @('/nologo','/c','/GS-',"/Fo$work\native.obj","$work\native.c")
    Invoke-FixtureCompiler "$tools/link.exe" @('/nologo','/dll','/noentry','/nodefaultlib',"/implib:$work\native.lib","/out:$Out\Native.dll","$work\native.obj")
}
Get-ChildItem -File $Out | Select-Object Name,Length
