using System.Security.Cryptography;
using System.Text;

namespace Yuanque.Host;

public enum SecretName { Server, OpenRouter, DeepSeek }

/// <summary>后端令牌和 API Key。用 Windows 自带的 DPAPI 加密后存盘，只有当前 Windows 账号能解开。</summary>
public sealed class Secrets(Home home)
{
    private readonly Lock _gate = new();
    private readonly Dictionary<SecretName, string?> _cache = [];

    private static string FileOf(SecretName name) => name switch
    {
        SecretName.Server => "server-token.dpapi",
        SecretName.OpenRouter => "openrouter-key.dpapi",
        _ => "deepseek-key.dpapi",
    };

    public string? Get(SecretName name)
    {
        lock (_gate)
        {
            if (_cache.TryGetValue(name, out var known)) return known;
            return _cache[name] = home.Read(FileOf(name)) is { } sealedText ? Open(sealedText.Trim()) : null;
        }
    }

    /// <summary>空文字表示删除。</summary>
    public void Set(SecretName name, string value)
    {
        var text = value.Trim();
        if (text.Any(c => char.IsWhiteSpace(c) || c is '"' or '\'' or '\\')) throw new ArgumentException("不能有空格或引号");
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
