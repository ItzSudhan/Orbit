# Orbit Windows helper. Started on demand by the Orbit app (only while a phone is connected) and
# kept alive while needed. Reads one JSON request per line on stdin, writes one JSON reply per line:
#   {"id":1,"cmd":"volume.get"}            -> {"id":1,"ok":true,"result":{"level":40,"muted":false}}
#   {"id":2,"cmd":"volume.set","level":30} / {"cmd":"mute.set","muted":true}
#   {"id":3,"cmd":"media.state"}           -> {"result":{source,title,artist,album,playing,position,duration} | null}
#   {"id":4,"cmd":"media.artwork"}         -> {"result":"<base64 image>" | null}
#   {"id":5,"cmd":"media.action","action":"playpause"|"play"|"pause"|"next"|"previous"|"seek","value":ms}
#   {"id":6,"cmd":"sleep"}
$ErrorActionPreference = 'Stop'
[Console]::InputEncoding = [System.Text.Encoding]::UTF8
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
[Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IAudioEndpointVolume {
  int f(); int g(); int h(); int i();
  int SetMasterVolumeLevelScalar(float fLevel, System.Guid pguidEventContext);
  int j();
  int GetMasterVolumeLevelScalar(out float pfLevel);
  int k(); int l(); int m(); int n();
  int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, System.Guid pguidEventContext);
  int GetMute(out bool pbMute);
}
[Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IMMDevice { int Activate(ref System.Guid id, int clsCtx, int activationParams, out IAudioEndpointVolume aev); }
[Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IMMDeviceEnumerator { int f(); int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice endpoint); }
[ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDeviceEnumeratorComObject { }
public class OrbitAudio {
  static IAudioEndpointVolume Vol() {
    var enumerator = new MMDeviceEnumeratorComObject() as IMMDeviceEnumerator;
    IMMDevice dev = null;
    Marshal.ThrowExceptionForHR(enumerator.GetDefaultAudioEndpoint(0, 1, out dev));
    IAudioEndpointVolume epv = null;
    var epvid = typeof(IAudioEndpointVolume).GUID;
    Marshal.ThrowExceptionForHR(dev.Activate(ref epvid, 23, 0, out epv));
    return epv;
  }
  public static float GetVolume() { float v = -1; Marshal.ThrowExceptionForHR(Vol().GetMasterVolumeLevelScalar(out v)); return v; }
  public static void SetVolume(float v) { Marshal.ThrowExceptionForHR(Vol().SetMasterVolumeLevelScalar(v, System.Guid.Empty)); }
  public static bool GetMute() { bool m; Marshal.ThrowExceptionForHR(Vol().GetMute(out m)); return m; }
  public static void SetMute(bool m) { Marshal.ThrowExceptionForHR(Vol().SetMute(m, System.Guid.Empty)); }
}
"@

# --- Now playing via WinRT GlobalSystemMediaTransportControls (Windows 10 1809+). Optional. ---
$script:media = $null
try {
  Add-Type -AssemblyName System.Runtime.WindowsRuntime
  $script:asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
      $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
  [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime] | Out-Null
  [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime] | Out-Null
  $script:media = $true
} catch { $script:media = $null }

function Await($op, [Type]$type) {
  $t = $script:asTaskGeneric.MakeGenericMethod($type).Invoke($null, @($op))
  $t.Wait(3000) | Out-Null
  $t.Result
}

function Get-Session {
  if (-not $script:media) { return $null }
  if (-not $script:mgr) {
    $script:mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
  }
  $script:mgr.GetCurrentSession()
}

function Media-State {
  $s = Get-Session
  if (-not $s) { return $null }
  $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
  $info = $s.GetPlaybackInfo()
  $tl = $s.GetTimelineProperties()
  $pos = $tl.Position
  if ($info.PlaybackStatus -eq 'Playing') { $pos = $pos + ([DateTimeOffset]::Now - $tl.LastUpdatedTime) }
  $src = $s.SourceAppUserModelId
  @{
    source   = $src
    title    = [string]$p.Title
    artist   = [string]$p.Artist
    album    = [string]$p.AlbumTitle
    playing  = ($info.PlaybackStatus -eq 'Playing')
    position = [long]$pos.TotalMilliseconds
    duration = [long]($tl.EndTime - $tl.StartTime).TotalMilliseconds
  }
}

function Media-Artwork {
  $s = Get-Session
  if (-not $s) { return $null }
  $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
  if (-not $p.Thumbnail) { return $null }
  $stream = Await ($p.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
  $net = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
  $ms = New-Object System.IO.MemoryStream
  $net.CopyTo($ms)
  [Convert]::ToBase64String($ms.ToArray())
}

function Media-Action($req) {
  $s = Get-Session
  if (-not $s) { return $false }
  $op = switch ($req.action) {
    'playpause' { $s.TryTogglePlayPauseAsync() }
    'play' { $s.TryPlayAsync() }
    'pause' { $s.TryPauseAsync() }
    'next' { $s.TrySkipNextAsync() }
    'previous' { $s.TrySkipPreviousAsync() }
    'seek' { $s.TryChangePlaybackPositionAsync([long]([double]$req.value * 10000)) }
    default { $null }
  }
  if (-not $op) { return $false }
  Await $op ([bool])
}

function Handle($req) {
  switch ($req.cmd) {
    'volume.get' { return @{ level = [int][Math]::Round([OrbitAudio]::GetVolume() * 100); muted = [OrbitAudio]::GetMute() } }
    'volume.set' { [OrbitAudio]::SetVolume([float]([Math]::Max(0, [Math]::Min(100, [double]$req.level)) / 100)); return $true }
    'mute.set' { [OrbitAudio]::SetMute([bool]$req.muted); return $true }
    'media.state' { return Media-State }
    'media.artwork' { return Media-Artwork }
    'media.action' { return Media-Action $req }
    'sleep' {
      Add-Type -AssemblyName System.Windows.Forms
      [System.Windows.Forms.Application]::SetSuspendState([System.Windows.Forms.PowerState]::Suspend, $false, $false) | Out-Null
      return $true
    }
    'ping' { return 'pong' }
    default { throw "unknown command $($req.cmd)" }
  }
}

[Console]::Out.WriteLine('{"ready":true}')
[Console]::Out.Flush()
while ($true) {
  $line = [Console]::In.ReadLine()
  if ($null -eq $line) { break }
  if ($line.Trim().Length -eq 0) { continue }
  $req = $null
  try {
    $req = $line | ConvertFrom-Json
    $res = Handle $req
    $out = @{ id = $req.id; ok = $true; result = $res }
  } catch {
    $id = $null; if ($req) { $id = $req.id }
    $out = @{ id = $id; ok = $false; error = $_.Exception.Message }
  }
  [Console]::Out.WriteLine(($out | ConvertTo-Json -Compress -Depth 4))
  [Console]::Out.Flush()
}
