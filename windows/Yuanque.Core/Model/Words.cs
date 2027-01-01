using System.Globalization;
using System.Text;
using System.Text.Json;

namespace Yuanque.Model;

/// <summary>界面上的话，中文和英文。各平台都有的在 docs/words.json，只有 Windows 有的在 windows/words.json，规则见 docs/文案.md。</summary>
public static class Words
{
    private static readonly Dictionary<string, Entry> All = Load("words.json").Concat(Load("windows-words.json")).ToDictionary();
    // 测试要同时跑两种语言，只在自己那条线上换
    private static readonly AsyncLocal<bool?> Here = new();
    private static bool _english;

    public static bool English => Here.Value ?? _english;

    /// <summary>写给系统看的语言名。</summary>
    public static string Tag => English ? "en-US" : "zh-CN";

    /// <param name="chosen">设置里选的：zh、en，空的是跟随系统。</param>
    /// <param name="system">系统的首选语言，比如 zh-TW。</param>
    public static void Use(string? chosen, string system) => _english = Choose(chosen, system);

    /// <summary>系统是中文的，不管简繁都用简体中文，其他语言一律用英文。</summary>
    public static bool Choose(string? chosen, string system) => chosen switch
    {
        "en" => true,
        "zh" => false,
        _ => !(system.Equals("zh", StringComparison.OrdinalIgnoreCase) || system.StartsWith("zh-", StringComparison.OrdinalIgnoreCase)),
    };

    /// <summary>只在当前这条线上换语言，测试用。</summary>
    public static void Speak(bool english) => Here.Value = english;

    /// <summary>取一句话，把 {名字} 换成内容。</summary>
    public static string Say(string key, params ReadOnlySpan<(string Name, object Value)> fills) => Fill(All[key].In(English, null), fills);

    /// <summary>带数量的一句话，英文要分单复数。数量填在 {n} 里。</summary>
    public static string Count(string key, int n, params ReadOnlySpan<(string Name, object Value)> fills) => Fill(All[key].In(English, n).Replace("{n}", n.ToString(CultureInfo.InvariantCulture)), fills);

    /// <summary>放在一行或一句的开头，英文第一个字母要大写。</summary>
    public static string Cap(string text) => English && text.Length > 0 && char.IsLower(text[0]) ? char.ToUpperInvariant(text[0]) + text[1..] : text;

    /// <summary>几个名字：中文用顿号，英文最后两个之间用 and。</summary>
    public static string Names(IEnumerable<string> names)
    {
        var list = names.ToList();
        if (!English || list.Count < 2) return string.Join("、", list);
        return $"{string.Join(", ", list[..^1])} and {list[^1]}";
    }

    /// <summary>一行里并列的几样东西。空的跳过。</summary>
    public static string List(params IEnumerable<string> parts) => string.Join(English ? ", " : "，", parts.Where(p => p != ""));

    /// <summary>几个分句：中文用逗号连成一句，英文各成一句。空的跳过。</summary>
    public static string Clauses(params IEnumerable<string> parts) => English
        ? string.Join(" ", parts.Where(p => p != "").Select(p => Cap(p) + "."))
        : string.Join("，", parts.Where(p => p != "")) + "。";

    /// <summary>几句话连着写。</summary>
    public static string Sentences(params IEnumerable<string> parts) => string.Join(English ? " " : "", parts.Where(p => p != ""));

    private static string Fill(string text, ReadOnlySpan<(string Name, object Value)> fills)
    {
        var said = new StringBuilder();
        for (var i = 0; i < text.Length; i++)
        {
            if (text[i] != '{') { said.Append(text[i]); continue; }
            var end = text.IndexOf('}', i);
            var name = text[(i + 1)..end];
            string? value = null;
            foreach (var fill in fills) if (fill.Name == name) value = Convert.ToString(fill.Value, CultureInfo.InvariantCulture);
            if (value is null) throw new ArgumentException($"“{text}”里的 {{{name}}} 没有填");
            if (!English)
            {
                // 汉字后面跟着“5 小时额度”这样数字开头的，中间空一格；“1 月 12 日”后面不空
                if (value != "" && said.Length > 0 && IsHan(said[^1]) && char.IsAsciiLetterOrDigit(value[0])) said.Append(' ');
                if (name == "when" && value.EndsWith('日') && end + 1 < text.Length && text[end + 1] == ' ') end++;
            }
            said.Append(value);
            i = end;
        }
        return said.ToString();
    }

    private static bool IsHan(char c) => c is >= '\u4e00' and <= '\u9fff';

    private static Dictionary<string, Entry> Load(string name)
    {
        using var file = typeof(Words).Assembly.GetManifestResourceStream(name)!;
        using var json = JsonDocument.Parse(file);
        return json.RootElement.EnumerateObject().ToDictionary(p => p.Name, p =>
        {
            var en = p.Value.GetProperty("en");
            var plural = en.ValueKind == JsonValueKind.Object;
            return new Entry(p.Value.GetProperty("zh").GetString()!, (plural ? en.GetProperty("other") : en).GetString()!, plural ? en.GetProperty("one").GetString() : null);
        });
    }

    private sealed record Entry(string Zh, string En, string? One)
    {
        public string In(bool english, int? n) => !english ? Zh : n == 1 && One is not null ? One : En;
    }
}
