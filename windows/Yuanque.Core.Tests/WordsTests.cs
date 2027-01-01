using System.Runtime.CompilerServices;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Yuanque.Tests;

/// <summary>中英文对照表：两边都有、占位一样、用到的都在、没有写死的中文。</summary>
public partial class WordsTests
{
    private static readonly string Root = Path.GetFullPath(Path.Combine(Here(), "..", ".."));

    private static string Here([CallerFilePath] string path = "") => Path.GetDirectoryName(path)!;

    private static Dictionary<string, JsonElement> Table(params string[] path) => JsonDocument.Parse(File.ReadAllText(Path.Combine([Root, .. path]))).RootElement.EnumerateObject().ToDictionary(p => p.Name, p => p.Value);

    private static IEnumerable<string> Code(string pattern) => new[] { "Yuanque", "Yuanque.Core" }.SelectMany(d => Directory.GetFiles(Path.Combine(Root, "windows", d), pattern, SearchOption.AllDirectories))
        .Where(f => !f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}") && !f.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}"));

    [GeneratedRegex(@"\{(\w+)\}")]
    private static partial Regex Blank();

    [GeneratedRegex(@"[一-鿿，。：；、（）]")]
    private static partial Regex Han();

    [GeneratedRegex("\"([a-zA-Z]+(?:\\.[a-zA-Z_]+)*)\"")]
    private static partial Regex Quoted();

    [Fact]
    public void BothLanguagesFillTheSameBlanks()
    {
        var (shared, own) = (Table("docs", "words.json"), Table("windows", "words.json"));
        Assert.Empty(shared.Keys.Intersect(own.Keys));
        foreach (var (key, value) in shared.Concat(own))
        {
            var en = value.GetProperty("en");
            string[] said = en.ValueKind == JsonValueKind.Object ? [en.GetProperty("one").GetString()!, en.GetProperty("other").GetString()!] : [en.GetString()!];
            var blanks = Blank().Matches(value.GetProperty("zh").GetString()!).Select(m => m.Value).Order().ToList();
            foreach (var text in said)
            {
                Assert.True(blanks.SequenceEqual(Blank().Matches(text).Select(m => m.Value).Order()), $"{key} 两种语言要填的内容不一样");
                Assert.True(key is "settings.language.zh" || !Han().IsMatch(text), $"{key} 的英文里有汉字");
                Assert.DoesNotContain("—", text);
            }
        }
    }

    [Fact]
    public void EveryKeyInUseExists()
    {
        var (shared, own) = (Table("docs", "words.json"), Table("windows", "words.json"));
        var used = new HashSet<string>();
        foreach (var file in Code("*.xaml"))
            foreach (Match m in Regex.Matches(File.ReadAllText(file), @"\{w:Say Key=([\w.]+)\}"))
            {
                Assert.True(shared.ContainsKey(m.Groups[1].Value) || own.ContainsKey(m.Groups[1].Value), $"{Path.GetFileName(file)} 用了没有的 {m.Groups[1].Value}");
                used.Add(m.Groups[1].Value);
            }
        foreach (var file in Code("*.cs"))
        {
            var text = File.ReadAllText(file);
            foreach (Match m in Regex.Matches(text, @"Words\.(?:Say|Count)\(""([\w.]+)""")) Assert.True(shared.ContainsKey(m.Groups[1].Value) || own.ContainsKey(m.Groups[1].Value), $"{Path.GetFileName(file)} 用了没有的 {m.Groups[1].Value}");
            used.UnionWith(Quoted().Matches(text).Select(m => m.Groups[1].Value));
        }
        Assert.Empty(own.Keys.Except(used));
    }

    /// <summary>引号里的中文都该在对照表里。注释和给程序员看的报错不算。</summary>
    [Fact]
    public void NoChineseOutsideTheTable()
    {
        foreach (var file in Code("*.cs").Concat(Code("*.xaml")))
        {
            if (Path.GetFileName(file) is "Words.cs" or "Format.cs") continue;
            var xaml = file.EndsWith(".xaml", StringComparison.Ordinal);
            var text = Regex.Replace(File.ReadAllText(file), xaml ? "<!--.*?-->" : @"(?m)(^\s*//.*$)|(\s//\s.*$)|(new JsonException\("".*?""\))|(/\*.*?\*/)", "", xaml ? RegexOptions.Singleline : RegexOptions.None);
            foreach (Match m in Regex.Matches(text, "\"[^\"\n]*\"")) Assert.False(Han().IsMatch(m.Value), $"{Path.GetFileName(file)} 里写死了 {m.Value}");
        }
    }

    [Theory]
    [InlineData(null, "zh-CN", false)]
    [InlineData("", "zh-TW", false)]
    [InlineData("", "zh-Hans-SG", false)]
    [InlineData("", "en-SG", true)]
    [InlineData("", "ja", true)]
    [InlineData("zh", "en-US", false)]
    [InlineData("en", "zh-CN", true)]
    public void LanguageFollowsTheSystem(string? chosen, string system, bool english) => Assert.Equal(english, Words.Choose(chosen, system));

    [Fact]
    public void EnglishReadsNaturally()
    {
        Words.Speak(true);
        var zone = Samples.Singapore;
        var now = Samples.Now;
        Assert.Equal(["less than 1 min", "48 min", "1 h 26 min", "2 h", "1 day", "3 days"], new[] { 0.5, 48, 86, 120, 1500, 4700 }.Select(m => Format.Duration(TimeSpan.FromMinutes(m))));
        Assert.Equal(["resets at 15:46", "resets tomorrow at 00:20", "resets Mon at 14:20", "resets on Feb 1"], new[] { 86.0, 600, 72 * 60, 16 * 24 * 60 + 600 }.Select(m => Format.Resets(now.AddMinutes(m), now, zone)));
        Assert.Equal(["999", "12.3K", "456K", "1.2M", "99.9M", "123M", "1.2B"], new[] { 999L, 12_345, 456_789, 1_234_567, 99_999_999, 123_456_789, 1_234_567_890 }.Select(Format.Tokens));
        Assert.Equal("Claude Code, Codex and Kiro", Words.Names(["Claude Code", "Codex", "Kiro"]));
        Assert.Equal("half", Forecasts.UsageReport.Tenths(0.5));
        Assert.Equal("1 time", Words.Count("usage.times", 1));
        Assert.Equal("SiliconFlow", Provider.SiliconFlow.Name());
    }
}
