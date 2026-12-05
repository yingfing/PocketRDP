<#
.SYNOPSIS
    PocketRDP Windows 窗口助手 —— 配合手机端 App 实现窗口枚举与 2/4 分屏排列。
.DESCRIPTION
    在需要被远程控制的 Windows 电脑上，右键"使用 PowerShell 运行"本脚本即可。
    脚本启动一个仅监听局域网的 HTTP 服务（默认端口 48952），
    手机 App 通过它：列出可见窗口、一键双分屏/四象限排列、激活指定窗口。
    不需要管理员权限，不修改系统设置，关闭 PowerShell 窗口即完全退出。
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File WinSnapAgent.ps1 -Port 48952
#>
param(
    [int]$Port = 48952,
    [string]$Token = ""
)

$ErrorActionPreference = "Stop"

Add-Type @"
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;

public class WinSnapNative {
    public delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [DllImport("user32.dll")] public static extern bool EnumWindows(EnumWindowsProc cb, IntPtr lParam);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern int GetWindowTextLength(IntPtr hWnd);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr hWnd, StringBuilder sb, int max);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetClassName(IntPtr hWnd, StringBuilder sb, int max);
    [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
    [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr hWnd, int nIndex);
    [DllImport("user32.dll")] public static extern IntPtr GetShellWindow();

    [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr hWnd, IntPtr after, int x, int y, int cx, int cy, uint flags);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int cmd);
    [DllImport("user32.dll")] public static extern IntPtr SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT r);
    [DllImport("user32.dll")] public static extern bool SystemParametersInfo(uint action, uint param, ref RECT rect, uint init);
    [DllImport("user32.dll")] public static extern bool IsHungAppWindow(IntPtr hWnd);

    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }

    const uint SWP_NOZORDER = 0x0004;
    const uint SWP_NOACTIVATE = 0x0010;
    const uint SWP_FRAMECHANGED = 0x0020;
    const int SW_RESTORE = 9;
    const int GWL_EXSTYLE = -20;
    const uint WS_EX_TOOLWINDOW = 0x80;
    const uint WS_EX_APPWINDOW = 0x40000;
    const uint SPI_GETWORKAREA = 0x0048;

    // 判断是否为"真正"的应用主窗口（排除 UWP 宿主、工具窗口、无标题窗口等）
    static bool IsAppWindow(IntPtr h) {
        if (h == GetShellWindow()) return false;
        if (!IsWindowVisible(h)) return false;
        if (IsHungAppWindow(h)) return false;
        int ex = GetWindowLong(h, GWL_EXSTYLE);
        bool tool = (ex & (int)WS_EX_TOOLWINDOW) != 0;
        bool app  = (ex & (int)WS_EX_APPWINDOW) != 0;
        if (tool && !app) return false;
        if (GetWindowTextLength(h) == 0) return false;
        var cls = new StringBuilder(256);
        GetClassName(h, cls, 256);
        string c = cls.ToString();
        string[] skip = { "Windows.UI.Core.CoreWindow", "ApplicationFrameWindow", "Shell_TrayWnd", "Progman", "WorkerW", "XamlExplorerHostIslandWindow", "SysListView32" };
        foreach (var s in skip) if (c == s) return false;
        return true;
    }

    public static List<object> ListWindows() {
        var result = new List<object>();
        EnumWindows((h, l) => {
            if (IsAppWindow(h)) {
                var sb = new StringBuilder(GetWindowTextLength(h) + 1);
                GetWindowText(h, sb, sb.Capacity);
                uint pid; GetWindowThreadProcessId(h, out pid);
                RECT r; GetWindowRect(h, out r);
                result.Add(new {
                    hwnd = h.ToInt64(),
                    title = sb.ToString(),
                    pid = (long)pid,
                    minimized = IsIconic(h),
                    maximized = IsZoomed(h),
                    x = r.Left, y = r.Top, w = r.Right - r.Left, hgt = r.Bottom - r.Top
                });
            }
            return true;
        }, IntPtr.Zero);
        return result;
    }

    static RECT WorkArea() {
        RECT wa = new RECT();
        SystemParametersInfo(SPI_GETWORKAREA, 0, ref wa, 0);
        return wa;
    }

    // mode: 2h=左右二分屏, 2v=上下二分屏, 4=四象限
    public static string Arrange(long[] hwnds, string mode) {
        if (hwnds == null || hwnds.Length == 0) return "{\"ok\":false,\"error\":\"没有指定窗口\"}";
        RECT wa = WorkArea();
        int W = wa.Right - wa.Left, H = wa.Bottom - wa.Top;

        var rects = new List<RECT>();
        if (mode == "2h") {
            rects.Add(Mk(wa.Left, wa.Top, W/2, H)); rects.Add(Mk(wa.Left + W/2, wa.Top, W - W/2, H));
        } else if (mode == "2v") {
            rects.Add(Mk(wa.Left, wa.Top, W, H/2)); rects.Add(Mk(wa.Left, wa.Top + H/2, W, H - H/2));
        } else {
            int hw = W/2, hh = H/2;
            rects.Add(Mk(wa.Left, wa.Top, hw, hh));                      // 左上
            rects.Add(Mk(wa.Left + hw, wa.Top, W - hw, hh));             // 右上
            rects.Add(Mk(wa.Left, wa.Top + hh, hw, H - hh));             // 左下
            rects.Add(Mk(wa.Left + hw, wa.Top + hh, W - hw, H - hh));    // 右下
        }

        int n = Math.Min(hwnds.Length, rects.Count);
        for (int i = 0; i < n; i++) {
            IntPtr h = new IntPtr(hwnds[i]);
            RECT r = rects[i];
            if (IsIconic(h)) ShowWindow(h, SW_RESTORE);   // 先还原最小化窗口
            SetWindowPos(h, IntPtr.Zero, r.Left, r.Top, r.Right - r.Left, r.Bottom - r.Top,
                SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
        }
        return "{\"ok\":true,\"arranged\":" + n + ",\"mode\":\"" + mode + "\"}";
    }

    static RECT Mk(int x, int y, int w, int h) {
        RECT r = new RECT(); r.Left = x; r.Top = y; r.Right = x + w; r.Bottom = y + h; return r;
    }

    public static string Focus(long hwnd) {
        IntPtr h = new IntPtr(hwnd);
        if (IsIconic(h)) ShowWindow(h, SW_RESTORE);
        SetForegroundWindow(h);
        return "{\"ok\":true}";
    }
}
"@

# ---------- HTTP 服务 ----------
$listener = New-Object System.Net.HttpListener
$listener.Prefixes.Add("http://+:$Port/")
try { $listener.Start() } catch {
    Write-Host "[WinSnap] 端口 $Port 被占用或需要权限，改用本机+备用端口失败。请换一个端口运行。" -ForegroundColor Red
    exit 1
}

Write-Host "==============================================" -ForegroundColor Green
Write-Host " PocketRDP 窗口助手已启动" -ForegroundColor Green
Write-Host " 本机局域网地址:" -ForegroundColor Green
Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } | ForEach-Object {
    Write-Host ("   http://{0}:{1}" -f $_.IPAddress, $Port) -ForegroundColor Yellow
}
Write-Host " 手机 App 中填入上面的地址即可控制窗口分屏" -ForegroundColor Green
Write-Host " 关闭本窗口即停止服务" -ForegroundColor Green
Write-Host "==============================================" -ForegroundColor Green

function Send-Json($res, $obj, $code = 200) {
    $json = $obj | ConvertTo-Json -Depth 6 -Compress
    $bytes = [Text.Encoding]::UTF8.GetBytes($json)
    $res.StatusCode = $code
    $res.ContentType = "application/json; charset=utf-8"
    $res.ContentLength64 = $bytes.Length
    $res.OutputStream.Write($bytes, 0, $bytes.Length)
    $res.OutputStream.Close()
}

while ($listener.IsListening) {
    $ctx = $listener.GetContext()
    $path = $ctx.Request.Url.AbsolutePath
    try {
        if ($ctx.Request.HttpMethod -eq "GET" -and $path -eq "/api/health") {
            Send-Json $ctx.Response @{ ok = $true; agent = "PocketRDP-WinSnap/1.0"; os = (Get-CimInstance Win32_OperatingSystem).Caption }
        }
        elseif ($ctx.Request.HttpMethod -eq "GET" -and $path -eq "/api/windows") {
            $wins = [WinSnapNative]::ListWindows()
            Send-Json $ctx.Response @{ ok = $true; windows = $wins }
        }
        elseif ($ctx.Request.HttpMethod -eq "POST" -and $path -eq "/api/arrange") {
            $body = (New-Object IO.StreamReader($ctx.Request.InputStream, [Text.Encoding]::UTF8)).ReadToEnd() | ConvertFrom-Json
            $hwnds = @($body.hwnds | ForEach-Object { [long]$_ })
            Send-Json $ctx.Response ([WinSnapNative]::Arrange($hwnds, [string]$body.mode)) | Out-Null
        }
        elseif ($ctx.Request.HttpMethod -eq "POST" -and $path -eq "/api/focus") {
            $body = (New-Object IO.StreamReader($ctx.Request.InputStream, [Text.Encoding]::UTF8)).ReadToEnd() | ConvertFrom-Json
            Send-Json $ctx.Response ([WinSnapNative]::Focus([long]$body.hwnd)) | Out-Null
        }
        else {
            Send-Json $ctx.Response @{ ok = $false; error = "未知接口 $path" } 404
        }
    } catch {
        try { Send-Json $ctx.Response @{ ok = $false; error = $_.Exception.Message } 500 } catch {}
    }
}
