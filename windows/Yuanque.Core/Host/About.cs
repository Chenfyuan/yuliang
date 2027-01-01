using System.Reflection;

namespace Yuanque.Host;

public static class About
{
    /// <summary>程序自己的版本，编译时从仓库根目录的 VERSION 来。</summary>
    public static string Version { get; } =
        (typeof(About).Assembly.GetCustomAttribute<AssemblyInformationalVersionAttribute>()?.InformationalVersion ?? "0.0.0").Split('+')[0];
}
