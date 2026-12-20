# Flow · Android VPN 客户端

Flow 是一款面向 Android 9 及以上 ARM64 设备的个人 VPN 客户端。它使用 Android VpnService 和 Mihomo，支持 Clash YAML 订阅、本地文件导入、分应用代理、域名规则、双跳和局域网代理共享。

[下载 v0.9.2 正式版 APK](https://github.com/SchriefferLab/Flow/releases/download/v0.9.2/Flow-0.9.2-arm64-release.apk) · [版本说明与校验文件](https://github.com/SchriefferLab/Flow/releases/tag/v0.9.2)

项目不提供节点或订阅。使用前请准备自己的配置。

## 安装与升级

- 适用于 Android 9 及以上的 ARM64 设备，包名为 `io.flowvpn.mobile`，版本码为 12。
- 此版本使用独立的正式签名，包含从此前本地测试签名到正式签名的轮换记录。使用原测试版的用户可先尝试覆盖安装。若系统拒绝升级，请先保留原安装和订阅来源，卸载会清除本地配置。
- 正式版签名证书 SHA-256 为 `1f9cfde6cd1e6f74506465c58b63aad328c4fb8ee721676eb01aec63af1c6793`。安装包文件的 SHA-256 见发布页的 `SHA256SUMS.txt`。

## v0.9.2 更新

选择节点时，左侧可编辑，右侧可测速。编辑支持跨来源勾选、分组全选和全部选中。批量删除需要再次确认，未删除节点保留对应的测速结果。

首次启动为浅色。可在设置中选择浅色或深色，手动选择会保留。

## 1.0.0 本地测试（版本码 14）

本地测试包沿用测试签名。升级后断开 Flow，打开「设置 → 管理订阅 → 更新现有订阅」并确认应用。本地文件需重新导入。旧列表仍能使用，但在更新前不包含完整分流配置。

- 「线路与保护 → 协议栈」默认 MIPS，可切回 gVisor 或选择 System、Mixed。网络发生变化时重新检查上游 DNS 与连通性。
- 「规则设置 → 使用订阅配置」默认开启。先匹配本地自定义域名，再按所选来源的规则处理。默认优先手选节点，直连或拒绝优先的选择组保持原顺序。开启「沿用策略组默认选择」后，各组可按订阅自行选线，首页节点不一定是实际出口。选择默认直连将跳过订阅末尾的 MATCH。
- 全局和双跳模式暂停订阅分流与自定义订阅 DNS。手动开启加密 DNS 时优先使用 Flow 的设置。订阅中的直连规则可能使部分流量不经过代理。仅导入可信配置，策略组健康检查和外部 HTTPS 规则集可能产生额外网络访问。应用规则受 Android 包可见性限制。
- 对比速度时，在同一网络手选同一节点，关闭双跳和自动选线，先用全局模式下载同一文件，再对比规则模式。HTTPS 延迟、首页连通性与持续下载速度是不同指标。

## 0.9.3 本地测试

节点列表和自动选线改用 Mihomo 的 HTTPS 延迟测试。主站检测失败时通过同一条链路请求备用站点。已导入的订阅需要手动更新一次，才能读取订阅指定的节点 DNS。仅采用内置列表内的解析服务，不导入控制接口或监听端口。可以在「流量与诊断」中单独测试当前节点，测试不会启动系统 VPN。手机已启用的其他 VPN 可能影响结果。

## 首页与设置

未连接和正在连接时，首页隐藏实时速度和网站检测。VPN 连接后，回到首页会经当前代理访问 speed.cloudflare.com，验证 HTTPS 并读取 256 字节。失败时再验证 www.gstatic.com/generate_204。结果只反映这些站点的可达性。设置底部的作者头像随安装包提供，点按在外部打开 [GitHub 主页](https://github.com/SchriefferLab)。

长按选项可查看说明，弹出时间跟随 Android 的长按设置。输入框保留长按粘贴操作，长按上方小标题查看填写说明。手机和平板可横竖屏切换，宽屏首页采用左右分栏。使用 Python Playwright 和 Edge 运行 `python tests/layout.py` 检查布局、主题动画、开关和长按交互。

## 使用

1. 打开「设置 → 添加订阅」，粘贴可信的 HTTPS Clash YAML 链接，或点击「从文件导入」选择本地 Clash YAML（不超过 3 MB，允许无扩展名）。链接订阅与本地文件各保存一组，导入只替换同组数据。支持 proxies、简单内嵌节点提供器、策略组、分流规则及部分 DNS 配置。暂不支持远程节点提供器或本地路径规则集。不会导入订阅提供的监听端口或外部控制器。测速由内核经节点请求 https://cp.cloudflare.com/generate_204，不代表下载带宽。
2. 首页点击节点，左侧「编辑节点」支持逐个勾选、分组全选、全部选中及批量删除。点击删除后核对数量并确认。右侧「测试延迟」可测试所有节点。重新导入或更新订阅时，来源中仍存在的节点会再次出现。延迟不超过 150 ms 为绿色，更高为黄色，连接失败或超时为红色。规则模式默认所有未匹配流量走所选节点。在「规则设置」添加域名后缀，子域名自动匹配，较长规则优先。全局模式忽略这些规则。默认仅配置 IPv4。
3. 分应用代理支持仅所选应用或排除所选应用。仅列出有桌面入口的应用，返回设置后应用名单生效。Flow 自身排除在隧道之外。
4. 点击电源键并接受系统 VPN 请求会取代当前手机 VPN。若当前电脑依赖手机 VPN，请先准备备用网络。通知可断开。隧道启动后，通过认证的本地代理发起 Cloudflare HTTPS 验证。线路可用只代表该代理请求成功。
5. 系统开启热点或 USB 网络共享后，在 Flow 中打开对应开关。连接 VPN 后，另一台设备填入页面中的 HTTP 或 SOCKS5 代理地址和端口 7897，用户名 flow，密码见手机页面。仅使用可信局域网，默认每次连接重新生成密码。不自动接管其他设备全部流量，忽略代理的程序可能直连。关闭 Flow 共享不会关闭系统热点。没有识别出网卡时不会监听全部地址。
6. 订阅以 Android Keystore 和 AES-GCM 保存。加载期间会短暂写入私有配置文件。不要上传密钥、配置或带令牌的日志。

## 线路与诊断

- 双跳入口按订阅、文件分组，当前出口不能兼任入口，选择有效入口后才开启。

- 线路与保护。自动选线通过最多 12 个候选出口测试 HTTPS 请求，优先选择有有效延迟的节点。双跳使用入口连接出口。开启故障切换后，连续两次失败换一个出口，最多重试三次，成功后重新计数。自动检测约 45 秒一次，失败后约 15 秒一次。检测站点故障会影响判断。
- 加密 DNS 走代理使用 Cloudflare DoH，节点自身域名需独立直连加密解析，开启加密 DNS 时会排除订阅中的明文解析地址。未采用订阅 DNS 且仅开启 IPv6 时采用直连 DoH。这些设置不等同于系统断网保护，不保证分应用排除项、直连规则、应用自带 DNS 或共享设备的全部流量都受保护。
- 网络共享仅支持 HTTP 和 SOCKS5 的 TCP 请求。线路验证通过后才绑定，网卡检查周期约 2 秒。共享不限时。默认断开 VPN 时关闭两个共享开关。开启「断开 VPN 后保留共享」后，VPN 断开时暂停转发并加密保存密码，下次线路验证通过且有对应网卡时恢复共享。密码轮换会断开共享，重建内核监听可能短暂影响现有连接。
- 订阅更新先预览。节点名用于识别增删及保留选择，不比较同名节点的全部凭据。取消不会写入。更新后需重新指定双跳入口。
- 流量与诊断显示本次会话内核上下行合计与速率、分流范围和验证状态。完整测速会从 Cloudflare 下载约 5 MB，显示延迟和单连接下载速率，不测试上传。复制诊断只包含页面摘要，请自行检查剪贴板内容。
- 当前没有系统常驻 VPN 或系统阻断开关。不要将本地验证视作系统防泄漏证明。

## 在 Windows 上构建

PowerShell 7.4+、JDK 17、Android SDK 34、Build Tools 34.0.0、Python 3、curl。设置 JAVA_HOME、ANDROID_HOME，项目目录运行 `pwsh -File build.ps1`。首次下载固定 SHA256 的依赖并生成本地调试签名。输出 build/Flow-0.9.3-arm64.apk。自行构建的测试包与正式版签名不同，不能直接覆盖正式版。维护者使用 `-Release` 和本地签名材料生成正式 APK，仓库不包含任何签名密钥。

```powershell
git clone https://github.com/SchriefferLab/Flow.git
Set-Location Flow
pwsh -File build.ps1
```

## 测试

在装有 Microsoft Edge 的 Windows 电脑上运行以下命令。界面测试使用模拟接口，无需提供真实订阅。

```powershell
python -m pip install playwright
python -X utf8 tests/ui.py
python -X utf8 tests/layout.py
```

`pwsh -File build.ps1 -NetworkProbe` 生成独立测试包，使用固定的本地模拟节点验证 Cloudflare HTTPS 和主站失败后的备用站点，不读取个人订阅。

单独的 `pwsh -File build.ps1 -Probe` 生成 Probe.apk。只在自己的测试设备和可信 USB 链路运行 Probe，它使用临时测试密码和固定本地目标。启动 io.flowvpn.probe/io.flowvpn.mobile.Probe 后 7 秒内执行 `python tests/usb.py 手机USB网卡地址`。该包不申请 VPN，不含真实订阅。测试结束卸载 io.flowvpn.probe。

## 依赖

本项目采用 GPL-3.0。JNI 接口适配 [Clash Meta for Android v2.11.38](https://github.com/MetaCubeX/ClashMetaForAndroid/tree/v2.11.38)，构建从其 arm64 发布包提取 libbridge.so 和 libclash.so。使用 [SnakeYAML 2.3](https://bitbucket.org/snakeyaml/snakeyaml)（Apache-2.0）解析 YAML。[Mihomo 对应源码](https://github.com/MetaCubeX/mihomo/tree/af0c8cd6fe314e01cad8bb6bfbe3df717262a1a0) 位于上游 Android 项目的子模块。发布页提供 Flow 及上述依赖的源码归档与许可文件。构建脚本会下载并校验依赖，第三方组件遵循各自的许可证。
