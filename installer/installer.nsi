; =====================================================================
;  Installateur Windows : Prism Launcher preconfigure pour le serveur.
;  Installation par utilisateur uniquement, AUCUN droit administrateur.
;  Compile par scripts/build_installer.sh (makensis 3.x), qui passe :
;    APPNAME, INSTANCE_ID, APPVERSION, STAGE, OUTFILE
; =====================================================================
Unicode true
ManifestDPIAware true
RequestExecutionLevel user
SetCompressor /SOLID lzma

!include "MUI2.nsh"
!include "FileFunc.nsh"
!include "LogicLib.nsh"

Name "${APPNAME}"
OutFile "${OUTFILE}"
InstallDir "$LOCALAPPDATA\${APPNAME}"
InstallDirRegKey HKCU "Software\${APPNAME}" "InstallDir"
BrandingText "${APPNAME} ${APPVERSION}"

VIProductVersion "1.0.0.0"
VIAddVersionKey /LANG=1036 "ProductName" "${APPNAME}"
VIAddVersionKey /LANG=1036 "FileDescription" "Installateur ${APPNAME}"
VIAddVersionKey /LANG=1036 "FileVersion" "${APPVERSION}"
VIAddVersionKey /LANG=1036 "ProductVersion" "${APPVERSION}"
VIAddVersionKey /LANG=1036 "LegalCopyright" "Prism Launcher : GPL-3.0. Minecraft : Mojang/Microsoft, non affilie."

!define UNINST_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APPNAME}"

; ---- Apparence ----
!define MUI_ICON "${STAGE}\res\icon.ico"
!define MUI_UNICON "${STAGE}\res\icon.ico"
!define MUI_WELCOMEFINISHPAGE_BITMAP "${STAGE}\res\welcome.bmp"
!define MUI_UNWELCOMEFINISHPAGE_BITMAP "${STAGE}\res\welcome.bmp"
!define MUI_HEADERIMAGE
!define MUI_HEADERIMAGE_RIGHT
!define MUI_HEADERIMAGE_BITMAP "${STAGE}\res\header.bmp"
!define MUI_ABORTWARNING

!define MUI_WELCOMEPAGE_TITLE "Installation de ${APPNAME}"
!define MUI_WELCOMEPAGE_TEXT "Cet assistant installe le lanceur du serveur ${APPNAME} pour votre compte Windows uniquement.$\r$\n$\r$\nAucun droit administrateur n'est demande.$\r$\n$\r$\nIl vous faut un compte Microsoft possedant Minecraft Java Edition.$\r$\n$\r$\nCliquez sur Suivant pour continuer."
!insertmacro MUI_PAGE_WELCOME
!define MUI_LICENSEPAGE_BUTTON "Suivant >"
!define MUI_LICENSEPAGE_TEXT_BOTTOM "Lisez ces informations puis cliquez sur Suivant."
!insertmacro MUI_PAGE_LICENSE "${STAGE}\NOTICE.txt"
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\prismlauncher.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Lancer ${APPNAME} maintenant"
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

!insertmacro MUI_LANGUAGE "French"

; ---------------------------------------------------------------------
Function .onVerifyInstDir
  ; Interdit Program Files et Windows : ecriture impossible sans admin.
  StrLen $1 $PROGRAMFILES
  StrCpy $2 $INSTDIR $1
  StrCmp $2 $PROGRAMFILES 0 +2
    Abort
  StrLen $1 $PROGRAMFILES64
  StrCpy $2 $INSTDIR $1
  StrCmp $2 $PROGRAMFILES64 0 +2
    Abort
  StrLen $1 $WINDIR
  StrCpy $2 $INSTDIR $1
  StrCmp $2 $WINDIR 0 +2
    Abort
FunctionEnd

Section "Lanceur" SecMain
  SectionIn RO

  ; Ferme proprement si le lanceur tourne deja (sinon fichiers verrouilles).
  nsExec::Exec 'taskkill /IM prismlauncher.exe /T'
  Sleep 800

  ; --- Prism Launcher (binaire officiel non modifie, mode portable) ---
  SetOutPath "$INSTDIR"
  File /r "${STAGE}\prism\*.*"

  ; --- Theme, fond d'ecran, icone ---
  SetOutPath "$INSTDIR\themes\frontline"
  File /r "${STAGE}\themes\frontline\*.*"
  SetOutPath "$INSTDIR\catpacks"
  File "${STAGE}\catpacks\frontline.jpg"
  SetOutPath "$INSTDIR\icons"
  File "/oname=frontline.png" "${STAGE}\res\icon.png"
  SetOutPath "$INSTDIR"
  File "${STAGE}\res\icon.ico"
  File "${STAGE}\NOTICE.txt"

  ; --- Reglages globaux : seulement a la premiere installation ---
  ${IfNot} ${FileExists} "$INSTDIR\prismlauncher.cfg"
    File "${STAGE}\prismlauncher.cfg"
  ${EndIf}

  ; --- Instance du serveur ---
  CreateDirectory "$INSTDIR\instances\${INSTANCE_ID}\.minecraft"
  SetOutPath "$INSTDIR\instances\${INSTANCE_ID}"
  ${IfNot} ${FileExists} "$INSTDIR\instances\${INSTANCE_ID}\instance.cfg"
    File "${STAGE}\instance\instance.cfg"
  ${EndIf}
  ${IfNot} ${FileExists} "$INSTDIR\instances\${INSTANCE_ID}\mmc-pack.json"
    File "${STAGE}\instance\mmc-pack.json"
  ${EndIf}
  ; Le programme de mise a jour des mods est toujours remplace.
  SetOutPath "$INSTDIR\instances\${INSTANCE_ID}\.minecraft"
  File "${STAGE}\instance\packwiz-installer-bootstrap.jar"
  ${IfNot} ${FileExists} "$INSTDIR\instances\${INSTANCE_ID}\.minecraft\packwiz-installer.jar"
    File "${STAGE}\instance\packwiz-installer.jar"
  ${EndIf}

  ; --- Raccourcis (bureau + menu Demarrer de l'utilisateur) ---
  SetOutPath "$INSTDIR"
  CreateShortcut "$DESKTOP\${APPNAME}.lnk" "$INSTDIR\prismlauncher.exe" "" "$INSTDIR\icon.ico" 0
  CreateDirectory "$SMPROGRAMS\${APPNAME}"
  CreateShortcut "$SMPROGRAMS\${APPNAME}\${APPNAME}.lnk" "$INSTDIR\prismlauncher.exe" "" "$INSTDIR\icon.ico" 0
  CreateShortcut "$SMPROGRAMS\${APPNAME}\Jouer directement.lnk" "$INSTDIR\prismlauncher.exe" "--launch ${INSTANCE_ID}" "$INSTDIR\icon.ico" 0
  CreateShortcut "$SMPROGRAMS\${APPNAME}\Desinstaller ${APPNAME}.lnk" "$INSTDIR\uninstall.exe"

  ; --- Desinstallation (registre utilisateur HKCU, pas HKLM) ---
  WriteUninstaller "$INSTDIR\uninstall.exe"
  WriteRegStr HKCU "Software\${APPNAME}" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "${UNINST_KEY}" "DisplayName" "${APPNAME}"
  WriteRegStr HKCU "${UNINST_KEY}" "DisplayVersion" "${APPVERSION}"
  WriteRegStr HKCU "${UNINST_KEY}" "Publisher" "${APPNAME}"
  WriteRegStr HKCU "${UNINST_KEY}" "DisplayIcon" "$INSTDIR\icon.ico"
  WriteRegStr HKCU "${UNINST_KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINST_KEY}" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegDWORD HKCU "${UNINST_KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINST_KEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UNINST_KEY}" "EstimatedSize" "$0"
SectionEnd

; ---------------------------------------------------------------------
Section "Uninstall"
  nsExec::Exec 'taskkill /IM prismlauncher.exe /T'
  Sleep 800

  Delete "$DESKTOP\${APPNAME}.lnk"
  RMDir /r "$SMPROGRAMS\${APPNAME}"
  DeleteRegKey HKCU "${UNINST_KEY}"
  DeleteRegKey HKCU "Software\${APPNAME}"

  MessageBox MB_YESNO|MB_ICONQUESTION "Supprimer aussi les donnees du jeu ?$\r$\n$\r$\n(compte connecte, reglages, captures d'ecran, mondes solo)$\r$\n$\r$\nNon = seul le programme est supprime, une reinstallation retrouvera tout." IDYES wipe

  ; Programme seul : binaires Prism, theme, outils.
  RMDir /r "$INSTDIR\iconengines"
  RMDir /r "$INSTDIR\imageformats"
  RMDir /r "$INSTDIR\platforms"
  RMDir /r "$INSTDIR\styles"
  RMDir /r "$INSTDIR\tls"
  RMDir /r "$INSTDIR\jars"
  RMDir /r "$INSTDIR\themes\frontline"
  Delete "$INSTDIR\*.dll"
  Delete "$INSTDIR\prismlauncher*.exe"
  Delete "$INSTDIR\qt.conf"
  Delete "$INSTDIR\qtlogging.ini"
  Delete "$INSTDIR\manifest.txt"
  Delete "$INSTDIR\icon.ico"
  Delete "$INSTDIR\NOTICE.txt"
  Delete "$INSTDIR\uninstall.exe"
  Goto done

  wipe:
  RMDir /r "$INSTDIR"

  done:
SectionEnd
