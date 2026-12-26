# Rebuild the laboratory project only. Never open an imported Unity project here.
[CmdletBinding()]
param([string]$Cli="unity",[Parameter(Mandatory)][string]$Editor,
      [string]$Version="6000.7.0f1",[string]$Project="out/dev4-unity-project",
      [ValidateSet('Mono','WebGL')][string]$Target='Mono')
$ErrorActionPreference='Stop'
$Project=[IO.Path]::GetFullPath($Project)
$marker=Join-Path $Project '.otd-fixture'
if((Test-Path -LiteralPath $Project) -and !(Test-Path -LiteralPath $marker)){throw 'Choose an empty laboratory directory'}
function Write-LabSource([string]$relative,[string]$source){
    $path=Join-Path $Project $relative
    [void][IO.Directory]::CreateDirectory((Split-Path $path))
    [IO.File]::WriteAllText($path,$source,[Text.UTF8Encoding]::new($false))
}
Write-LabSource '.otd-fixture' 'OpenTheDoor 00.4'
Write-LabSource 'ProjectSettings/ProjectVersion.txt' "m_EditorVersion: $Version"
Write-LabSource 'Packages/manifest.json' '{"dependencies":{}}'
Write-LabSource 'Assets/OrchidMarker.cs' @'
using UnityEngine;
public sealed class OrchidMarker : MonoBehaviour {
    public static string Route(int stage){return stage > 0 ? "https://orchid.example.org/api/config" : "wss://orchid.example.org/lobby";}
    void Start(){Debug.Log(Route(Application.isEditor ? 0 : 1));}
}
'@
Write-LabSource 'Assets/Editor/MakeOrchid.cs' @'
using UnityEngine;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.SceneManagement;
using UnityEditor.Build.Reporting;
public static class MakeOrchid {
    public static void Mono(){Create(false);}
    public static void WebGL(){Create(true);}
    static void Create(bool web) {
        var scene=EditorSceneManager.NewScene(NewSceneSetup.EmptyScene,NewSceneMode.Single);
        new GameObject("Orchid").AddComponent<OrchidMarker>();
        if(!EditorSceneManager.SaveScene(scene, "Assets/Orchid.unity"))throw new System.Exception("Save failed");
        PlayerSettings.companyName="OpenTheDoor";
        PlayerSettings.productName="Orchid";
        PlayerSettings.bundleVersion="4.2.0";
        if(!web) PlayerSettings.SetScriptingBackend(NamedBuildTarget.Standalone,ScriptingImplementation.Mono2x);
        else PlayerSettings.WebGL.compressionFormat=WebGLCompressionFormat.Disabled;
        var report=BuildPipeline.BuildPlayer(new BuildPlayerOptions {
            scenes=new[]{"Assets/Orchid.unity"},
            target=web ? BuildTarget.WebGL : BuildTarget.StandaloneWindows64,
            locationPathName=web?"BuildWeb":"BuildMono/Orchid.exe",
            options=BuildOptions.None
        });
        if(report.summary.result!=BuildResult.Succeeded)throw new System.Exception("Build failed");
        Debug.Log("ORCHID_COMPILED "+report.summary.totalSize);
    }
}
'@
$build=if($Target -eq 'Mono'){'Win64'}else{'WebGL'}
& $Cli run $Project --editor-path $Editor --timeout 420 --log-file "$Project/$Target.log" --no-tail --non-interactive -- -nographics -buildTarget $build -executeMethod "MakeOrchid.$Target"
if($LASTEXITCODE -ne 0){throw "Unity build failed, see $Project/$Target.log"}
Select-String -Path "$Project/$Target.log" -Pattern 'ORCHID_COMPILED|error CS|Build completed' | ForEach-Object {$_.Line}
