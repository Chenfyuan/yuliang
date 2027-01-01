using System.Text.Json;
using Yuanque.Net;
using Yuanque.Parse;
using static Yuanque.Model.Provider;
using static Yuanque.Model.WindowKind;
using static Yuanque.Tests.Samples;

namespace Yuanque.Tests;

public class HistoryTests
{
    private static Reading Claude(double used, double ago, double resetsIn = 60) => Of(ClaudeCode, FiveHour, used, Min(ago), Min(resetsIn)) with { Source = Source.ClaudeStatusLine };

    [Fact]
    public void IdleSessionReportingOldNumberIsIgnored()
    {
        var h = new History();
        Assert.True(h.Add(Claude(40, 10)));
        Assert.False(h.Add(Claude(25, 5)));
        Assert.False(h.Add(Claude(90, 4, -240)));
        Assert.Equal(40, h.Latest.Single().UsedPercent);
    }

    [Fact]
    public void NewWindowStartsFromZero()
    {
        var h = new History([Claude(90, 10, -5)]);
        Assert.True(h.Add(Claude(1, 1, 295)));
        Assert.Equal(1, h.Latest.Single().UsedPercent);
    }

    [Fact]
    public void DirectAnswerMayGoDown()
    {
        var h = new History([Of(Codex, Week, 80, Min(10), Days(3)) with { Source = Source.CodexLog }]);
        Assert.True(h.Add(Of(Codex, Week, 20, Min(1), Days(3)) with { Source = Source.CodexAppServer }));
    }

    [Fact]
    public void UnchangedReadingsCollapse()
    {
        var h = new History();
        for (var ago = 120; ago >= 0; ago--) h.Add(Claude(40, ago));
        Assert.True(h.All.Count < 20, $"{h.All.Count}");
        Assert.All(h.All.Zip(h.All.Skip(1)), p => Assert.True(p.Second.ObservedAt - p.First.ObservedAt <= Min(10)));
        Assert.Equal(Now, h.Latest.Single().ObservedAt);
    }

    [Fact]
    public void OlderReadingsFromServerSlotIn()
    {
        var h = new History([Claude(40, 0)]);
        Assert.True(h.Add(Claude(20, 30)));
        Assert.False(h.Add(Claude(20, 30)));
        Assert.Equal([20, 40], h.All.Select(r => r.UsedPercent!.Value));
    }

    [Fact]
    public void PruneKeepsTheLastOne()
    {
        var h = new History([Claude(10, 60 * 24 * 20), Claude(10, 60 * 24 * 19)]);
        h.Prune(Now);
        Assert.Single(h.All);
    }

    [Theory]
    [InlineData("https://q.example.com", true)]
    [InlineData("http://100.101.2.3:8787", true)]
    [InlineData("http://192.168.1.5:8787", true)]
    [InlineData("http://box.tail1234.ts.net", true)]
    [InlineData("http://localhost:8787", true)]
    [InlineData("http://q.example.com", false)]
    [InlineData("http://8.8.8.8", false)]
    [InlineData("q.example.com", false)]
    [InlineData("", false)]
    [InlineData("ftp://x", false)]
    public void ServerAddressRules(string address, bool ok) => Assert.Equal(ok, YuanqueApi.ProblemWith(address) is null);

    /// <summary>安卓、后端和通用电脑版写的就是这个样子，一个字段都不能变。</summary>
    [Fact]
    public void WireFormatMatchesTheOtherApps()
    {
        const string line = """{"provider":"CLAUDE_CODE","window":"FIVE_HOUR","observedAt":"2027-01-15T06:20:00.123Z","source":"CLAUDE_STATUS_LINE","usedPercent":41.5,"resetsAt":"2027-01-15T07:46:00Z"}""";
        var reading = Json.ReadingOf(line)!;
        Assert.Equal((ClaudeCode, FiveHour, 41.5), (reading.Provider, reading.Window, reading.UsedPercent));
        Assert.Equal(line, JsonSerializer.Serialize(reading, Json.Wire));
        Assert.Null(Json.ReadingOf("""{"provider":"SOMETHING_NEW","window":"WEEK","observedAt":"2027-01-15T06:20:00Z","source":"KIRO_CLI"}"""));
    }
}
