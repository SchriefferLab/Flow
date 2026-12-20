param([switch]$Probe,[switch]$UiProbe,[switch]$NetworkProbe,[switch]$Release)
if($Release -and ($Probe -or $UiProbe -or $NetworkProbe)){throw 'Release signing is not available for probe builds.'}
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Set-Location $PSScriptRoot
if(!$env:JAVA_HOME){$env:JAVA_HOME='D:\android-build\jdk-17.0.13+11'}
if(!$env:ANDROID_HOME){$env:ANDROID_HOME='D:\android-build\sdk'}
New-Item -Force -ItemType Directory build | Out-Null
function Get-Dependency($path,$url,$sha){
 if(!(Test-Path $path)){curl.exe -fLsS $url -o $path}
 if((Get-FileHash $path).Hash -ne $sha){throw "Invalid dependency $path"}
}
Get-Dependency build/core.apk https://github.com/MetaCubeX/ClashMetaForAndroid/releases/download/v2.11.38/cmfa-2.11.38-meta-arm64-v8a-release.apk 8BB175599698C65590A16F58A0398E9CEEF7C356A9CC6BA6B75EDCA007EA72CA
Get-Dependency build/yaml.jar https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.3/snakeyaml-2.3.jar 63A76FE66B652360BD4C2C107E6F0258DAA7D4BB492008BA8C26FCD230FF9146
$bin=Join-Path $env:JAVA_HOME 'bin'
$bt=Join-Path $env:ANDROID_HOME 'build-tools/34.0.0'
$jar=Join-Path $env:ANDROID_HOME 'platforms/android-34/android.jar'
$dir="build/run-"+[guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Path "$dir/classes","$dir/gen","$dir/dex" | Out-Null
& "$bt/aapt2.exe" compile --dir res -o "$dir/res.zip"
$manifest='AndroidManifest.xml'
$extra=@()
if($Probe -or $UiProbe -or $NetworkProbe){
 $manifest="$dir/probe.xml"
 $activity=if($NetworkProbe){'io.flowvpn.mobile.NetworkProbe'}elseif($UiProbe){'io.flowvpn.mobile.UiProbe'}else{'io.flowvpn.mobile.Probe'}
 (Get-Content AndroidManifest.xml -Raw).Replace('.Main',$activity) | Set-Content $manifest
 $extra=@('--rename-manifest-package','io.flowvpn.probe')
}
& "$bt/aapt2.exe" link -I $jar --manifest $manifest @extra --java "$dir/gen" -A assets -o "$dir/app.apk" "$dir/res.zip"
$files=(Get-ChildItem src,"$dir/gen" -Recurse -Filter *.java).FullName
if($Probe){$files+='tests/Probe.java'}
if($NetworkProbe){$files+='tests/NetworkProbe.java'}
if($UiProbe){$files+='tests/UiProbe.java'}
& "$bin/javac.exe" -encoding UTF-8 --release 8 -classpath "$jar;build/yaml.jar" -d "$dir/classes" $files
& "$bin/jar.exe" cf "$dir/code.jar" -C "$dir/classes" .
& "$bin/java.exe" -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --min-api 28 --lib $jar --output "$dir/dex" "$dir/code.jar" build/yaml.jar
python -c "import sys,zipfile; a=zipfile.ZipFile(sys.argv[1]); z=zipfile.ZipFile(sys.argv[3],'w'); [z.writestr(i.filename,a.read(i),compress_type=i.compress_type) for i in a.infolist()];z.write(sys.argv[2],'classes.dex');[z.writestr(n,c.read(n),compress_type=zipfile.ZIP_DEFLATED) for c in [zipfile.ZipFile('build/core.apk')] for n in ['lib/arm64-v8a/libbridge.so','lib/arm64-v8a/libclash.so','assets/geoip.metadb','assets/geosite.dat','assets/ASN.mmdb']];z.close()" "$dir/app.apk" "$dir/dex/classes.dex" "$dir/packed.apk"
& "$bt/zipalign.exe" -f -p 4 "$dir/packed.apk" "$dir/aligned.apk"
$signer="$bt/lib/apksigner.jar"
if($Release){
 $keys=Join-Path $env:LOCALAPPDATA 'Flow/Signing'
 $out='build/Flow-1.0.1-arm64-release.apk'
 $secret=Get-Content -LiteralPath "$keys/release.dpapi" -Raw | ConvertTo-SecureString
 try{
  $env:FLOW_SIGN_PASS=[System.Net.NetworkCredential]::new('', $secret).Password
  & "$bin/java.exe" -jar $signer sign --ks "$keys/flow-release.p12" --ks-key-alias flow --ks-pass env:FLOW_SIGN_PASS --lineage "$keys/flow.lineage" --rotation-min-sdk-version 28 --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false --debuggable-apk-permitted false --out $out "$dir/aligned.apk"
 }finally{
  Remove-Item Env:FLOW_SIGN_PASS -ErrorAction SilentlyContinue
  $secret.Dispose()
 }
}else{
 if (!(Test-Path flow.keystore)) {
  & "$bin/keytool.exe" -genkeypair -keystore flow.keystore -alias trial -storepass android -keypass android -dname CN=LocalTrial -keyalg RSA -validity 3650
 }
 $out='build/Flow-1.0.1-arm64.apk'
 if($NetworkProbe){$out='build/NetworkProbe.apk'}
 if($Probe){$out='build/Probe.apk'}
 if($UiProbe){$out='build/UiProbe.apk'}
 & "$bin/java.exe" -jar $signer sign --ks flow.keystore --ks-pass pass:android --out $out "$dir/aligned.apk"
}
& "$bin/java.exe" -jar $signer verify --verbose --print-certs $out
