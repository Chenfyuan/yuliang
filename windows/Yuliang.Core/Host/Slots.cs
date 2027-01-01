using Yuliang.Forecasts;
using Yuliang.Model;

namespace Yuliang.Host;

/// <summary>首页上的一格：一个工具的额度，或者为什么还没有额度、差哪一步。</summary>
/// <param name="Note">要说明的话，没有就是空的。</param>
/// <param name="Fix">点一下就能解决的话，要做什么。</param>
public sealed record Slot(Provider Provider, ToolState? Tool, string Note = "", Fix? Fix = null);

public static class Slots
{
    /// <summary>没装的 Codex 和 Kiro 不占地方，在“数据来源”里能找到就行；关掉的都不出现。</summary>
    public static List<Slot> Of(AppState state, Overview overview)
    {
        var slots = new List<Slot>();
        foreach (var provider in Kinds.Metered.Where(state.Config.Shows))
        {
            var tool = overview.Tools.FirstOrDefault(t => t.Provider == provider);
            var link = state.Links.GetValueOrDefault(LinkOf(provider));
            if (tool is not null) slots.Add(tool.Stale && link is { Problem: { } old, Missing: false } ? new(provider, tool, $"{old}。", link.Fix) : new(provider, tool));
            else if (provider == Provider.ClaudeCode && link is { Missing: true }) slots.Add(new(provider, null, MissingClaude, link.Fix));
            else if (link is { Problem: { } problem, Missing: false }) slots.Add(new(provider, null, $"{problem}。", link.Fix));
        }
        return slots;
    }

    public const string MissingClaude = "还差一步：额度要靠官方的终端版来查，这台电脑上还没装。平时只用桌面 App 也要装，登录一次就行，以后不用打开它。";

    public static string LinkOf(Provider provider) => provider switch
    {
        Provider.ClaudeCode => Engine.Claude,
        Provider.Codex => Engine.Codex,
        Provider.Kiro => Engine.Kiro,
        Provider.OpenRouter => Engine.OpenRouter,
        _ => Engine.DeepSeek,
    };
}
