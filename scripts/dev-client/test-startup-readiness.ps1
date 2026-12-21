param([string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/client-lifecycle.ps1"
$directory = Join-Path $WorkspaceRoot ('build/reports/dev-client-regression/startup-readiness/' + [guid]::NewGuid())
$null = New-Item -ItemType Directory -Force -Path $directory
$python = (Get-Command python -ErrorAction Stop).Source
function Assert-True { param([bool]$Condition, [string]$Message) if (-not $Condition) { throw $Message } }
$fixture = @'
import json, os, sys
from pathlib import Path
from http.server import BaseHTTPRequestHandler, HTTPServer
root=Path(sys.argv[1]); mode=sys.argv[2]; loader=sys.argv[3]; version=sys.argv[4]; loaded=False; clicks=0; viewer_polls=0
onboarding=mode in ('onboarding','ambiguous-onboarding')
loading=mode.startswith('loading-')
onboarding_class='net.minecraft.client.gui.screens.AccessibilityOnboardingScreen'
button_class='net.minecraft.client.gui.components.Button$Plain'
loading_class='net.neoforged.neoforge.client.gui.LoadingErrorScreen'
loading_button_class='net.neoforged.neoforge.client.gui.widget.ExtendedButton'
class Client(BaseHTTPRequestHandler):
 def log_message(self,*args): pass
 def respond(self):
  global loaded, clicks, viewer_polls
  body=self.rfile.read(int(self.headers.get('Content-Length',0)))
  stop=False
  if self.path=='/state':
   player=(loaded if onboarding or loading else mode not in ('pending-world','bridge-only'))
   screen='ReceivingLevelScreen' if mode=='receiving' or (mode=='pending-world' and loaded) else ('TitleScreen' if not player else 'None')
   if onboarding and clicks==0: screen='AccessibilityOnboardingScreen'
   if loading and clicks==0: screen='LoadingErrorScreen'
   response={'playerLoaded':player,'screenSimpleName':screen}
   if screen=='LoadingErrorScreen': response['screenClass']=loading_class
  elif self.path=='/screen' and onboarding:
   widgets=[{'index':8,'type':button_class,'visible':True,'active':True},
            {'index':9,'type':button_class,'visible':False,'active':True},
            {'index':10,'type':button_class,'visible':True,'active':False},
            {'index':11,'type':button_class+'Subclass','visible':True,'active':True}]
   if mode=='ambiguous-onboarding': widgets.append({'index':12,'type':button_class,'visible':True,'active':True})
   response={'screenClass':onboarding_class,'widgets':widgets}
  elif self.path=='/screen' and loading:
   widgets=[] if mode=='loading-error' else [{'index':8,'type':loading_button_class,'message':'Proceed to main menu','visible':True,'active':True}]
   if mode=='loading-ambiguous-warning': widgets.append({'index':9,'type':loading_button_class,'message':'Proceed to main menu','visible':True,'active':True})
   response={'screenClass':loading_class,'widgets':widgets}
  elif self.path=='/click-widget' and mode=='onboarding' and clicks==0 and json.loads(body)=={'index':8}:
   clicks+=1; response={'ok':True,'index':8}
  elif self.path=='/click-widget' and mode in ('loading-warning','loading-warning-base') and clicks==0 and json.loads(body)=={'index':8}:
   clicks+=1; response={'ok':True,'index':8}
  elif self.path=='/capabilities': response={'ok':True,'protocolVersion':1,'loader':loader,'minecraftVersion':version,'backgroundInput':True}
  elif self.path=='/world/load' and (not onboarding or clicks==1): loaded=True; response={'ok':True}
  elif self.path=='/recipe-viewer/state':
   viewer_polls+=1
   response={'ok':True,'indexStackCount':0 if mode=='pending-viewer' else 1,'viewer':'jei'}
   if mode in ('rei-reloading','rei-status-missing','rei-reloaded'):
    response['viewer']='rei'
    if mode=='rei-reloading' or (mode=='rei-reloaded' and viewer_polls==1): response['reloading']=True
    elif mode=='rei-reloaded': response['reloading']=False
  elif self.path=='/client/stop': response={'ok':True}; stop=True
  else: self.send_error(404); return
  data=json.dumps(response).encode(); self.send_response(200); self.send_header('Content-Type','application/json'); self.send_header('Content-Length',str(len(data))); self.end_headers(); self.wfile.write(data)
  if stop: self.server.stopped=True
 def do_GET(self): self.respond()
 def do_POST(self): self.respond()
server=HTTPServer(('127.0.0.1',0),Client); (root/'workspace/run/dev-client-automation.json').write_text(json.dumps({'host':'127.0.0.1','port':server.server_port,'processId':os.getpid()})); server.stopped=False
while not server.stopped: server.handle_request()
'@
$fixture | Set-Content -LiteralPath "$directory/client.py" -Encoding utf8
& $python -c 'import ast, sys; ast.parse(open(sys.argv[1], encoding="utf-8-sig").read())' "$directory/client.py"
if ($LASTEXITCODE -ne 0) { throw 'Startup-readiness fixture failed Python syntax validation.' }
$viewerModes = @('pending-viewer', 'ready-viewer', 'rei-reloading', 'rei-status-missing', 'rei-reloaded')
$loadingModes = @('loading-warning', 'loading-warning-base', 'loading-error', 'loading-ambiguous-warning', 'loading-unsupported-version')
$modes = @('pending-world', 'receiving', 'ready', 'bridge-only', 'onboarding', 'ambiguous-onboarding') + $viewerModes + $loadingModes
foreach ($mode in $modes) {
    $root = Join-Path $directory $mode
    $null = New-Item -ItemType Directory -Force -Path "$root/workspace/run"
    $minecraftVersion = if ($mode -eq 'loading-warning-base') { '26.4' } elseif ($mode -eq 'loading-unsupported-version') { '26.5' } else { '26.4.1' }
    "@`"$python`" `"$directory/client.py`" `"$root`" $mode neoforge $minecraftVersion" | Set-Content -LiteralPath "$root/gradlew.bat" -Encoding ascii
    $ownership = $null; $cleanup = $null; $failure = $null; $launch = $null
    try {
        try {
            $launch = & "$PSScriptRoot/start-and-ready.ps1" -WorkspaceRoot $root -TimeoutSeconds 6 -CloseOnExit -MinimalRuntime -SkipRecipeViewerReady:($mode -notin $viewerModes) -LoadWorld:($mode -ne 'bridge-only')
            $ownership = $launch.ownership
        } catch {
            $failure = $_
            $ownership = $_.Exception.Data['ClientOwnership']
            $cleanup = $_.Exception.Data['ClientLifecycle']
        }
        $expectedFailure = $mode -in @('pending-world', 'receiving', 'pending-viewer', 'ambiguous-onboarding', 'rei-reloading', 'rei-status-missing',
            'loading-error', 'loading-ambiguous-warning', 'loading-unsupported-version')
        Assert-True (($null -ne $failure) -eq $expectedFailure) "$mode produced the wrong startup outcome."
        Assert-True ($null -ne $ownership -and $ownership.processId) "$mode lost owned startup identity."
        if ($expectedFailure) {
            $diagnosis = if ($mode -eq 'ambiguous-onboarding') { '*exactly one active Continue button*matched=2*' } elseif ($mode -in $loadingModes) { '*waiting for title screen*' } else { '*world/player or recipe-viewer readiness*' }
            Assert-True ($failure.Exception.Message -like $diagnosis -and $null -eq $launch) "$mode returned a launch product or lost its readiness diagnosis."
            if ($mode -eq 'rei-reloading') {
                Assert-True ($failure.Exception.Message -like '*viewer=rei, reloading=True*') "$mode lost the active reload diagnosis."
            }
        } else {
            Assert-True ($launch.baseUrl -and $launch.capabilities.backgroundInput) "$mode did not return a ready launch."
            Assert-True ($launch.onboardingContinued -eq ($mode -eq 'onboarding')) "$mode reported the wrong onboarding outcome."
            Assert-True ($launch.loadingWarningContinued -eq ($mode -in @('loading-warning', 'loading-warning-base'))) "$mode reported the wrong loading-warning outcome."
            if ($mode -eq 'rei-reloaded') {
                Assert-True ($launch.recipeViewer.reloading -is [bool] -and -not $launch.recipeViewer.reloading) "$mode returned before REI finished reloading."
            }
        }
    } finally {
        if ($null -ne $ownership -and $null -eq $cleanup) { $cleanup = Stop-OwnedClient -Ownership $ownership -WaitForRegression:$false }
        @{ ownership = $ownership; lifecycle = $cleanup; onboardingContinued = $launch.onboardingContinued; loadingWarningContinued = $launch.loadingWarningContinued; error = if ($failure) { $failure.Exception.Message } else { $null } } | ConvertTo-Json -Depth 16 | Set-Content -LiteralPath "$root/evidence.json"
    }
    Assert-True ($cleanup.ok -and -not $cleanup.forced -and -not (Get-Process -Id $ownership.processId -ErrorAction SilentlyContinue)) "$mode did not cleanly stop only its owned client."
}
[pscustomobject]@{ ok = $true; scenarios = $modes.Count; artifacts = $directory }
