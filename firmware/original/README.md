# 原厂固件备份

本目录按板型归档从未改动的原厂板子读出的完整 Flash 备份。每个文件都包含**来源板自己的出厂配置和 BLE 地址**，仅用于该板的归档/恢复参考，不能直接作为其他板子的通用量产镜像；给新板子刷写前仍须先读备份。

| 板型 | 文件 | 大小 | 读取起始地址 | SHA-256 |
|---|---|---:|---|---|
| ZKC42V | [`ZKC42V/firmware.bin`](ZKC42V/firmware.bin) | 1,048,576 B (`0x100000`) | `0x00400000` | `c87491b411051e21ffa45dfc230b67b23bb13b1b95740d6be3f5a53e1f4c50e0` |

## ZKC42V 备份说明

- 对应板型：`ZKC42VM-NA`（4.2 寸，带 NFC；配置区 `0x4A7014` 处为型号字符串 `ZKC42VM-NA`）。
- 读取范围：`0x400000–0x4FFFFF`，完整 1 MiB（包含 `0x400000–0x403FFF` 的保护/校准相关区域）。
- 读出日期：2026-12-25。
- 配置区 BLE 地址：`E0:A3:10:96:A2:21`（`CONF` 标签解析，高位置为 static random）。
- 布局特征：原厂镜像位于 `0x404000–0x4489DF`（281,056 B），并在 `0x455000–0x4999DF` 有一份逐字节相同的副本；配置/元数据集中在 `0x4A6000–0x4AAEFF`，原厂 `NVDS`/`BKUP`/`CONF` 位于 `0x4FC000`/`0x4FD000`/`0x4FE000`。
- 镜像内部另有字符串 `ZKC13F-NSE4`（`0x43C45C`，另一份副本中在 `0x48D45C`）；归档时该板配置页显示为 `ZKC42VM-NA`，后续刷写前请结合实物屏幕/丝印确认板型。

## 恢复方式

`tools\win\restore_42v.bat` 期望的是从 `0x404000` 开始的 `0xFC000` 字节切片，不是这份 1 MiB 全片文件的起点。可先切片到 `backup\zkc42v-app-0x404000.bin`：

```powershell
$src = [IO.File]::ReadAllBytes("firmware\original\ZKC42V\firmware.bin")
$slice = New-Object byte[] 0xFC000
[Array]::Copy($src, 0x4000, $slice, 0, 0xFC000)
[IO.File]::WriteAllBytes("backup\zkc42v-app-0x404000.bin", $slice)
```

切片大小 1,032,192 字节，SHA-256 为 `383584d1069233f918d00dfef1f33e4b29348730b7d1ad858389c57c60a94f3e`。之后运行 `tools\win\restore_42v.bat` 即可写回 `0x404000`，不会覆盖 `0x400000–0x403FFF`。
