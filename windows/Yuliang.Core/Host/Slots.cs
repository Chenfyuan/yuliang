using Yuliang.Forecasts;
using Yuliang.Model;

namespace Yuliang.Host;

/// <summary>首页上的一格：一个工具的额度，或者为什么还没有额度。</summary>
/// <param name="Note">要说明的话，没有就是空的。</param>
/// <param name="CanConnect">可以就地接入。</param>
/// <param name="CanHide">不用这个工具的人可以让它别再出现。</param>
/// <param name="Distro">要接入的是哪个 WSL，null 是 Windows 本机。</param>
public sealed record Slot(Provider Provider, ToolState? Tool, string Note = "", bool CanConnect = false, bool CanHide = false, string? Distro = null);

public static class Slots
{
    /// <summary>没装的 Codex 和 Kiro 不占地方，在“数据来源”里能找到就行。</summary>
    public static List<Slot> Of(AppState state, Overview overview, bool hideClaude)
    {
        var slots = new List<Slot>();
        foreach (var provider in Kinds.Metered.Where(state.Config.Shows))
        {
            var tool = overview.Tools.FirstOrDefault(t => t.Provider == provider);
            var slot = provider == Provider.ClaudeCode
                ? tool is null ? Claude(state, hideClaude) : new(provider, tool)
                : Automatic(state, provider, tool, provider == Provider.Codex ? Engine.Codex : Engine.Kiro);
            if (slot is not null) slots.Add(slot);
        }
        return slots;
    }

    private static Slot? Automatic(AppState state, Provider provider, ToolState? tool, string name)
    {
        var link = state.Links.GetValueOrDefault(name);
        var problem = link is { Problem: { } text, Missing: false } ? $"{text}。" : "";
        if (tool is not null) return new(provider, tool, tool.Stale ? problem : "");
        return problem == "" ? null : new(provider, null, problem);
    }

    private static Slot? Claude(AppState state, bool hide)
    {
        if (state.Claude is not { } local) return null;
        if (local == ClaudeState.Connected || state.WslClaude.ContainsValue(ClaudeState.Connected))
            return new(Provider.ClaudeCode, null, state.ClaudeSilent
                ? "已接入，但 Claude Code 还没给出额度。等它回完一条消息再看。只有 Pro、Max 和 Ultra 订阅有这份数据。"
                : "已接入，在等第一条数据。在终端里打开 Claude Code，发一条消息就有了。");
        if (hide) return null;
        var ready = state.WslClaude.FirstOrDefault(w => w.Value == ClaudeState.Ready).Key;
        if (local == ClaudeState.Ready || ready is not null)
            return new(Provider.ClaudeCode, null, "还没接入。接入后在终端里用它，这里就会显示额度。你原来的状态栏照常显示。", CanConnect: true, CanHide: true, Distro: local == ClaudeState.Ready ? null : ready);
        if (local == ClaudeState.Broken || !state.WslClaude.IsEmpty)
            return new(Provider.ClaudeCode, null, "它的 settings.json 不是有效的 JSON，修好后才能接入。", CanHide: true);
        return new(Provider.ClaudeCode, null, state.SleepingWsl.Count > 0
            ? $"Windows 里没找到。装在 WSL 里的话，先打开 {string.Join("、", state.SleepingWsl)}，一分钟内这里会出现接入按钮。"
            : "这台电脑上没找到它的命令行版。在终端里装好并打开一次，这里会出现接入按钮。", CanHide: true);
    }
}
