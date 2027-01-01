using System.Globalization;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Yuanque.Model;

namespace Yuanque.Parse;

/// <summary>各家格式随时会加字段、改类型，解析一律宽容：认不出就当没有，不抛异常。</summary>
public static class Json
{
    private static readonly JsonDocumentOptions Lenient = new() { AllowTrailingCommas = true, CommentHandling = JsonCommentHandling.Skip, AllowDuplicateProperties = true };

    public static JsonObject? Object(string text)
    {
        try { return JsonNode.Parse(text, null, Lenient) as JsonObject; }
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException) { return null; }
    }

    public static JsonObject? Obj(this JsonObject? o, string key) => Get(o, key) as JsonObject;

    public static string? Str(this JsonObject? o, string key) => Get(o, key) is JsonValue v ? v.GetValueKind() == JsonValueKind.String ? v.GetValue<string>() : v.ToJsonString() : null;

    public static double? Num(this JsonObject? o, string key) =>
        double.TryParse(o.Str(key), NumberStyles.Float, CultureInfo.InvariantCulture, out var n) && double.IsFinite(n) ? n : null;

    public static DateTimeOffset? Seconds(this JsonObject? o, string key) =>
        o.Num(key) is > 0 and < 100_000_000_000 and var n ? DateTimeOffset.FromUnixTimeSeconds((long)n) : null;

    public static DateTimeOffset? Time(this JsonObject? o, string key) =>
        DateTimeOffset.TryParse(o.Str(key), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var t) ? t : null;

    private static JsonNode? Get(JsonObject? o, string key)
    {
        try { return o is not null && o.TryGetPropertyValue(key, out var node) ? node : null; }
        catch (ArgumentException) { return null; }
    }

    /// <summary>窗口长度是各家自己报的，套餐会变，所以按分钟数归类，不按字段名猜。</summary>
    internal static WindowKind? WindowOf(long minutes) => minutes switch
    {
        >= 1 and <= 360 => WindowKind.FiveHour,
        >= 9_000 and <= 11_000 => WindowKind.Week,
        >= 39_000 and <= 46_000 => WindowKind.Month,
        _ => null,
    };

    /// <summary>存盘和同步用的格式，和安卓、后端一致。</summary>
    public static readonly JsonSerializerOptions Wire = new(JsonSerializerDefaults.Web)
    {
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        Converters = { new InstantConverter() },
    };

    public static readonly JsonSerializerOptions Pretty = new(Wire) { WriteIndented = true };

    public static Reading? ReadingOf(string line)
    {
        try { return JsonSerializer.Deserialize<Reading>(line, Wire); }
        catch (JsonException) { return null; }
    }

    /// <summary>时间一律写成 UTC 的 2027-01-01T08:00:00.123Z。</summary>
    private sealed class InstantConverter : JsonConverter<DateTimeOffset>
    {
        public override DateTimeOffset Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) => reader.GetDateTimeOffset().ToUniversalTime();

        public override void Write(Utf8JsonWriter writer, DateTimeOffset value, JsonSerializerOptions options) =>
            writer.WriteStringValue(value.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss.FFFFFFF'Z'", CultureInfo.InvariantCulture));
    }
}
