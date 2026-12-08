; Flint's additions to Tauri's NSIS installer (tauri.conf.json bundle > windows > nsis > installerHooks).

; Tauri's template includes this file after `SetCompressor /SOLID lzma` and before any file goes in, so the LZMA window
; can still be set: 64 MB instead of NSIS's 8 MB holds the whole app at once, about 58 KB off the installer. Unpacking is
; as fast as before; the installer uses up to 64 MB of memory while it runs.
SetCompressorDictSize 64

; Uninstall (never during an update):
; - "Delete the application data": Tauri's own step removes the folders named after the bundle identifier
;   (com.flintclient.desktop), which older versions of Flint used; Flint's data folder is named after the product
;   (src/channel.rs DATA_FOLDER, src/datadir.rs). PRODUCTNAME is the define Tauri's template gives the product name, so
;   production removes its own folder and the staging build ("Flint Client Staging", tauri.staging.conf.json) only its
;   own, never the real Flint's. Only when the player ticked the box. A test in src/channel.rs keeps this in step.
; - "Open at login": Tauri's own step removes the HKCU Run value named after the product (src/loginitem.rs writes it
;   under that name); this also removes Windows' Task Manager record for it (Explorer\StartupApproved\Run), which would
;   otherwise stay behind. Per-user only, like the rest of the installer.
; - "Use the high-performance graphics card" (src/gpupref.rs): the Windows graphics preferences Flint wrote for its Java,
;   listed under its own key, are taken back if they still say what Flint wrote; one the player set or changed stays.
!macro NSIS_HOOK_POSTUNINSTALL
  ${If} $UpdateMode <> 1
    DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run" "${PRODUCTNAME}"
    StrCpy $R1 0
    flint_gpu_loop:
      EnumRegValue $R2 HKCU "Software\${PRODUCTNAME}\GpuPreferences" $R1
      StrCmp $R2 "" flint_gpu_done
      ReadRegStr $R3 HKCU "Software\Microsoft\DirectX\UserGpuPreferences" $R2
      StrCmp $R3 "GpuPreference=2;" 0 +2
        DeleteRegValue HKCU "Software\Microsoft\DirectX\UserGpuPreferences" $R2
      IntOp $R1 $R1 + 1
      Goto flint_gpu_loop
    flint_gpu_done:
    DeleteRegKey HKCU "Software\${PRODUCTNAME}\GpuPreferences"
    DeleteRegKey /ifempty HKCU "Software\${PRODUCTNAME}"
  ${EndIf}
  ${If} $DeleteAppDataCheckboxState = 1
  ${AndIf} $UpdateMode <> 1
    SetShellVarContext current
    RmDir /r "$APPDATA\${PRODUCTNAME}"
  ${EndIf}
!macroend
