@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
powershell.exe -NoLogo -NoProfile -Command ^
 "$ErrorActionPreference='Stop';" ^
 "$adb=(Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source; if(!$adb){throw '需要先安装 Android Platform Tools 并将 adb 加入 PATH'};" ^
 "$phones=@(foreach($line in (& $adb devices -l)){if($line -match '^(\S+)\s+device\s+.*model:(\S+)'){[pscustomobject]@{id=$Matches[1];model=$Matches[2]}}});" ^
 "if(!$phones.Count){throw '请连接手机，开启 USB 调试并授权本机'}; for($i=0;$i -lt $phones.Count;$i++){Write-Host ($i+1) $phones[$i].model $phones[$i].id};" ^
 "$n=0; if(![int]::TryParse((Read-Host '输入已开启 Flow 数据线直连的手机序号'),[ref]$n) -or $n -lt 1 -or $n -gt $phones.Count){throw '已取消'}; $id=$phones[$n-1].id;" ^
 "& $adb -s $id forward --no-rebind tcp:17897 tcp:7897 | Out-Null; if($LASTEXITCODE){throw '本地端口 17897 已占用或设备已断开，未覆盖已有转发'};" ^
 "try{ $tcp=New-Object Net.Sockets.TcpClient; try{$tcp.Connect('127.0.0.1',17897); $tcp.ReceiveTimeout=4000; $stream=$tcp.GetStream(); $nl=[Environment]::NewLine; $req=[Text.Encoding]::ASCII.GetBytes(('CONNECT example.invalid:443 HTTP/1.1'+$nl+'Host: example.invalid:443'+$nl+$nl)); $stream.Write($req,0,$req.Length);$resp=(New-Object IO.StreamReader($stream)).ReadLine(); if($resp -notmatch '^HTTP/1\.[01] 407'){throw '请检查 Flow 线路可用，并开启数据线直连'}}finally{$tcp.Close()};" ^
 "Write-Host '已连接。请在需要联网的应用中选择 HTTP 或 SOCKS5，地址 127.0.0.1，端口 17897，用户名 flow，密码见手机网络共享页。';Write-Host '不会修改电脑系统代理和默认网络。'; [void](Read-Host '保持本窗口打开，按回车结束共享') }finally{if((& $adb forward --list) -match ('^'+[regex]::Escape($id)+'\s+tcp:17897\s+tcp:7897\s*$')){& $adb -s $id forward --remove tcp:17897}}"
if errorlevel 1 pause
