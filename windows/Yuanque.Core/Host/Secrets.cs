using System.Security.Cryptography;
using System.Text;
using Yuanque.Model;

namespace Yuanque.Host;

/// <summary>后端令牌和 API Key。用 Windows 自带的 DPAPI 加密后存盘，只有当前 Windows 账号能解开。</summary>
public sealed class Secrets(Home home)
{
    private readonly Lock _gate = new();
    private readonly Dictionary<string, string?> _cache = [];

    public const string Server = "server-token";

    public static string KeyOf(string id) => "key-" + id;

    private static string FileOf(string name) => name + ".dpapi";

    /// <summary>2.0 里每个服务只有一个 Key，文件名是服务的名字。</summary>
    private static string OldKeyOf(Provider provider) => provider == Provider.OpenRouter ? "openrouter-key" : "deepseek-key";

    public static Provider[] OldKeys(Home home) => [.. new[] { Provider.OpenRouter, Provider.DeepSeek }.Where(p => File.Exists(home.File(FileOf(OldKeyOf(p)))))];

    public static void MoveOldKey(Home home, Tracked account)
    {
        var old = home.File(FileOf(OldKeyOf(account.Provider)));
        if (File.Exists(old)) File.Move(old, home.File(FileOf(KeyOf(account.Id))), overwrite: true);
    }

    public string? Get(string name)
    {
        lock (_gate)
        {
            if (_cache.TryGetValue(name, out var known)) return known;
            return _cache[name] = home.Read(FileOf(name)) is { } sealedText ? Open(sealedText.Trim()) : null;
        }
    }

    /// <summary>空文字表示删除。</summary>
    public void Set(string name, string value)
    {
        var text = value.Trim();
        if (text.Any(c => char.IsWhiteSpace(c) || c is '"' or '\'' or '\\')) throw new ArgumentException(Words.Say("key.spaces"));
        lock (_gate)
        {
            if (text == "") home.Delete(FileOf(name));
            else home.Write(FileOf(name), Seal(text));
            _cache[name] = text == "" ? null : text;
        }
    }

    // 和 PowerShell 的 ConvertFrom-SecureString 同一种格式，通用电脑版存的也能读
    private static string Seal(string text)
    {
        var bytes = Encoding.Unicode.GetBytes(text);
        return Convert.ToHexStringLower(OperatingSystem.IsWindows() ? ProtectedData.Protect(bytes, null, DataProtectionScope.CurrentUser) : bytes);
    }

    private static string? Open(string hex)
    {
        try
        {
            var bytes = Convert.FromHexString(hex);
            return Encoding.Unicode.GetString(OperatingSystem.IsWindows() ? ProtectedData.Unprotect(bytes, null, DataProtectionScope.CurrentUser) : bytes);
        }
        catch (Exception e) when (e is CryptographicException or FormatException) { return null; }
    }
}
