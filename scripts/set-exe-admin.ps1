# Patches a Windows EXE's embedded RT_MANIFEST resource so it always launches as Administrator (UAC).
# Uses Win32 resource APIs directly — preserves all icons, version info, and other resources losslessly.
param(
    [Parameter(Mandatory = $true)]
    [string]$ExePath
)

$ErrorActionPreference = "Stop"
$resolved = (Resolve-Path $ExePath).Path
$item = Get-Item -LiteralPath $resolved
if ($item.IsReadOnly) {
    $item.IsReadOnly = $false
}

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class PeManifestPatcher {
    const uint LOAD_LIBRARY_AS_DATAFILE = 0x00000002;
    const uint LOAD_LIBRARY_AS_IMAGE_RESOURCE = 0x00000020;
    const int RT_MANIFEST = 24;

    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern IntPtr LoadLibraryEx(string lpFileName, IntPtr hFile, uint dwFlags);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool FreeLibrary(IntPtr hModule);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr FindResource(IntPtr hModule, IntPtr lpName, IntPtr lpType);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr LoadResource(IntPtr hModule, IntPtr hResInfo);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr LockResource(IntPtr hResData);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern uint SizeofResource(IntPtr hModule, IntPtr hResInfo);

    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern IntPtr BeginUpdateResource(string pFileName, bool bDeleteExistingResources);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool UpdateResource(IntPtr hUpdate, IntPtr lpType, IntPtr lpName, ushort wLanguage, byte[] lpData, uint cbData);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool EndUpdateResource(IntPtr hUpdate, bool fDiscard);

    public delegate bool EnumResLangProc(IntPtr hModule, IntPtr lpszType, IntPtr lpszName, ushort wIDLanguage, IntPtr lParam);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool EnumResourceLanguages(IntPtr hModule, IntPtr lpType, IntPtr lpName, EnumResLangProc lpEnumFunc, IntPtr lParam);

    public static string ReadManifest(string path, out ushort langId) {
        IntPtr hMod = LoadLibraryEx(path, IntPtr.Zero, LOAD_LIBRARY_AS_DATAFILE | LOAD_LIBRARY_AS_IMAGE_RESOURCE);
        if (hMod == IntPtr.Zero) throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
        try {
            IntPtr hRes = FindResource(hMod, (IntPtr)1, (IntPtr)RT_MANIFEST);
            if (hRes == IntPtr.Zero) throw new InvalidOperationException("RT_MANIFEST (ID=1) not found in " + path);
            ushort foundLang = 1033;
            EnumResourceLanguages(hMod, (IntPtr)RT_MANIFEST, (IntPtr)1, (m, t, n, lang, p) => {
                foundLang = lang;
                return false;
            }, IntPtr.Zero);
            langId = foundLang;
            uint size = SizeofResource(hMod, hRes);
            IntPtr hData = LoadResource(hMod, hRes);
            IntPtr ptr = LockResource(hData);
            byte[] buf = new byte[size];
            Marshal.Copy(ptr, buf, 0, (int)size);
            return Encoding.UTF8.GetString(buf).TrimStart('\uFEFF');
        } finally {
            FreeLibrary(hMod);
        }
    }

    public static void SetRequireAdministrator(string path) {
        ushort langId;
        string xml = ReadManifest(path, out langId);
        if (xml.Contains("level=\"requireAdministrator\"")) {
            Console.WriteLine("Already requireAdministrator (lang=" + langId + ")");
            return;
        }
        string updated;
        if (xml.Contains("level=\"asInvoker\"")) {
            updated = xml.Replace("level=\"asInvoker\"", "level=\"requireAdministrator\"");
        } else if (xml.Contains("level=\"highestAvailable\"")) {
            updated = xml.Replace("level=\"highestAvailable\"", "level=\"requireAdministrator\"");
        } else {
            throw new InvalidOperationException("Could not locate requestedExecutionLevel in manifest:\n" + xml);
        }
        byte[] data = Encoding.UTF8.GetBytes(updated);
        IntPtr hUpd = BeginUpdateResource(path, false);
        if (hUpd == IntPtr.Zero) throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
        bool ok = UpdateResource(hUpd, (IntPtr)RT_MANIFEST, (IntPtr)1, langId, data, (uint)data.Length);
        if (!ok) {
            int err = Marshal.GetLastWin32Error();
            EndUpdateResource(hUpd, true);
            throw new System.ComponentModel.Win32Exception(err);
        }
        if (!EndUpdateResource(hUpd, false)) {
            throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
        }
        string verify = ReadManifest(path, out langId);
        if (!verify.Contains("level=\"requireAdministrator\"")) {
            throw new InvalidOperationException("Verification failed after updating manifest.");
        }
        Console.WriteLine("Updated RT_MANIFEST to requireAdministrator (lang=" + langId + ", bytes=" + data.Length + ")");
    }
}
"@

[PeManifestPatcher]::SetRequireAdministrator($resolved)
