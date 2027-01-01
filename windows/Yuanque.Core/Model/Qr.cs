using System.Text;

namespace Yuanque.Model;

/// <summary>二维码。只做用得到的：UTF-8 字节、纠错等级 M、1 到 25 号大小。照 ISO/IEC 18004 写的。</summary>
public sealed class Qr
{
    private const int Largest = 25;
    // 下标是大小号，0 不用：每块多少个纠错码字、分几块
    private static readonly int[] EccPerBlock = [0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28];
    private static readonly int[] Blocks = [0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21];

    private readonly bool[,] _dark, _fixed;

    /// <summary>每边多少格，不含四周要留的白边。</summary>
    public int Size { get; }

    public int Version { get; }

    public bool this[int x, int y] => _dark[y, x];

    private Qr(int version, int? mask, byte[] words)
    {
        (Version, Size) = (version, version * 4 + 17);
        (_dark, _fixed) = (new bool[Size, Size], new bool[Size, Size]);
        DrawFixed();
        DrawWords(words);
        var best = mask ?? Enumerable.Range(0, 8).MinBy(m => { Mask(m); DrawFormat(m); var bad = Penalty(); Mask(m); return bad; });
        Mask(best);
        DrawFormat(best);
    }

    /// <param name="mask">测试时固定用哪种花样，平时自己挑最好认的。</param>
    public static Qr Of(string text, int? mask = null)
    {
        var bytes = Encoding.UTF8.GetBytes(text);
        int LengthBits(int version) => version < 10 ? 8 : 16;
        var fits = Enumerable.Range(1, Largest).FirstOrDefault(v => 4 + LengthBits(v) + bytes.Length * 8 <= DataWords(v) * 8);
        if (fits == 0) throw new ArgumentException("too long", nameof(text));

        var bits = new List<bool>();
        void Put(int value, int length) { for (var i = length - 1; i >= 0; i--) bits.Add((value >> i & 1) != 0); }
        Put(0b0100, 4);
        Put(bytes.Length, LengthBits(fits));
        foreach (var b in bytes) Put(b, 8);
        var room = DataWords(fits) * 8;
        Put(0, Math.Min(4, room - bits.Count));
        Put(0, (8 - bits.Count % 8) % 8);
        for (var pad = 0xEC; bits.Count < room; pad ^= 0xEC ^ 0x11) Put(pad, 8);
        var data = new byte[room / 8];
        for (var i = 0; i < bits.Count; i++) if (bits[i]) data[i / 8] |= (byte)(0x80 >> i % 8);
        return new(fits, mask, WithEcc(data, fits));
    }

    /// <summary>除去固定图案，一共能放多少个码字。</summary>
    private static int AllWords(int version)
    {
        var modules = (16 * version + 128) * version + 64;
        if (version >= 2)
        {
            var marks = version / 7 + 2;
            modules -= (25 * marks - 10) * marks - 55;
            if (version >= 7) modules -= 36;
        }
        return modules / 8;
    }

    private static int DataWords(int version) => AllWords(version) - EccPerBlock[version] * Blocks[version];

    /// <summary>分块算纠错码，再交错着排。</summary>
    private static byte[] WithEcc(byte[] data, int version)
    {
        int blocks = Blocks[version], ecc = EccPerBlock[version], all = AllWords(version);
        int shortOnes = blocks - all % blocks, shortData = all / blocks - ecc;
        var divisor = Divisor(ecc);
        var parts = new List<(byte[] Data, byte[] Ecc)>();
        for (int i = 0, at = 0; i < blocks; i++)
        {
            var length = shortData + (i < shortOnes ? 0 : 1);
            var part = data[at..(at + length)];
            at += length;
            parts.Add((part, Remainder(part, divisor)));
        }
        var result = new List<byte>(all);
        for (var i = 0; i <= shortData; i++) result.AddRange(parts.Where(p => i < p.Data.Length).Select(p => p.Data[i]));
        for (var i = 0; i < ecc; i++) result.AddRange(parts.Select(p => p.Ecc[i]));
        return [.. result];
    }

    private static byte Times(byte a, byte b)
    {
        var z = 0;
        for (var i = 7; i >= 0; i--)
        {
            z = z << 1 ^ (z >> 7) * 0x11D;
            z ^= (b >> i & 1) * a;
        }
        return (byte)z;
    }

    private static byte[] Divisor(int degree)
    {
        var result = new byte[degree];
        result[^1] = 1;
        byte root = 1;
        for (var i = 0; i < degree; i++)
        {
            for (var j = 0; j < degree; j++) result[j] = (byte)(Times(result[j], root) ^ (j + 1 < degree ? result[j + 1] : 0));
            root = Times(root, 2);
        }
        return result;
    }

    private static byte[] Remainder(byte[] data, byte[] divisor)
    {
        var result = new byte[divisor.Length];
        foreach (var b in data)
        {
            var factor = (byte)(b ^ result[0]);
            Array.Copy(result, 1, result, 0, result.Length - 1);
            result[^1] = 0;
            for (var i = 0; i < result.Length; i++) result[i] ^= Times(divisor[i], factor);
        }
        return result;
    }

    private void Fix(int x, int y, bool dark) => (_dark[y, x], _fixed[y, x]) = (dark, true);

    private void DrawFixed()
    {
        for (var i = 0; i < Size; i++) { Fix(6, i, i % 2 == 0); Fix(i, 6, i % 2 == 0); }
        foreach (var (cx, cy) in new[] { (3, 3), (Size - 4, 3), (3, Size - 4) })
            for (var dy = -4; dy <= 4; dy++)
                for (var dx = -4; dx <= 4; dx++)
                    if (cx + dx >= 0 && cx + dx < Size && cy + dy >= 0 && cy + dy < Size) Fix(cx + dx, cy + dy, Math.Max(Math.Abs(dx), Math.Abs(dy)) is not (2 or 4));
        var marks = MarksAt();
        for (var i = 0; i < marks.Length; i++)
            for (var j = 0; j < marks.Length; j++)
            {
                if ((i == 0 && (j == 0 || j == marks.Length - 1)) || (i == marks.Length - 1 && j == 0)) continue;
                for (var dy = -2; dy <= 2; dy++)
                    for (var dx = -2; dx <= 2; dx++) Fix(marks[i] + dx, marks[j] + dy, Math.Max(Math.Abs(dx), Math.Abs(dy)) != 1);
            }
        DrawFormat(0);
        if (Version < 7) return;
        var rest = Version;
        for (var i = 0; i < 12; i++) rest = rest << 1 ^ (rest >> 11) * 0x1F25;
        var bits = Version << 12 | rest;
        for (var i = 0; i < 18; i++)
        {
            var dark = (bits >> i & 1) != 0;
            Fix(Size - 11 + i % 3, i / 3, dark);
            Fix(i / 3, Size - 11 + i % 3, dark);
        }
    }

    /// <summary>对齐图案的中心在哪几行哪几列。</summary>
    private int[] MarksAt()
    {
        if (Version == 1) return [];
        var count = Version / 7 + 2;
        var step = (Version * 8 + count * 3 + 5) / (count * 4 - 4) * 2;
        return [6, .. Enumerable.Range(0, count - 1).Select(i => Size - 7 - i * step).Reverse()];
    }

    private void DrawFormat(int mask)
    {
        // 等级 M 的两位正好是 00
        var rest = mask;
        for (var i = 0; i < 10; i++) rest = rest << 1 ^ (rest >> 9) * 0x537;
        var bits = (mask << 10 | rest) ^ 0x5412;
        bool Bit(int i) => (bits >> i & 1) != 0;
        for (var i = 0; i <= 5; i++) Fix(8, i, Bit(i));
        Fix(8, 7, Bit(6));
        Fix(8, 8, Bit(7));
        Fix(7, 8, Bit(8));
        for (var i = 9; i < 15; i++) Fix(14 - i, 8, Bit(i));
        for (var i = 0; i < 8; i++) Fix(Size - 1 - i, 8, Bit(i));
        for (var i = 8; i < 15; i++) Fix(8, Size - 15 + i, Bit(i));
        Fix(8, Size - 8, true);
    }

    /// <summary>从右下角开始，两列一组上下来回地放。</summary>
    private void DrawWords(byte[] words)
    {
        var i = 0;
        for (var right = Size - 1; right >= 1; right -= 2)
        {
            if (right == 6) right = 5;
            for (var step = 0; step < Size; step++)
                for (var j = 0; j < 2; j++)
                {
                    var x = right - j;
                    var y = (right + 1 & 2) == 0 ? Size - 1 - step : step;
                    if (_fixed[y, x] || i >= words.Length * 8) continue;
                    _dark[y, x] = (words[i >> 3] >> 7 - (i & 7) & 1) != 0;
                    i++;
                }
        }
    }

    private void Mask(int mask)
    {
        for (var y = 0; y < Size; y++)
            for (var x = 0; x < Size; x++)
                _dark[y, x] ^= !_fixed[y, x] && mask switch
                {
                    0 => (x + y) % 2 == 0,
                    1 => y % 2 == 0,
                    2 => x % 3 == 0,
                    3 => (x + y) % 3 == 0,
                    4 => (x / 3 + y / 2) % 2 == 0,
                    5 => x * y % 2 + x * y % 3 == 0,
                    6 => (x * y % 2 + x * y % 3) % 2 == 0,
                    _ => ((x + y) % 2 + x * y % 3) % 2 == 0,
                };
    }

    /// <summary>标准里的四条扣分：一长串同色、两格见方的色块、像定位图案的花纹、黑白不匀。</summary>
    private int Penalty()
    {
        var score = 0;
        bool[] finder = [true, false, true, true, true, false, true];
        for (var turn = 0; turn < 2; turn++)
            for (var a = 0; a < Size; a++)
            {
                bool At(int b) => turn == 0 ? _dark[a, b] : _dark[b, a];
                for (int b = 0, run = 0; b < Size; b++)
                {
                    run = b > 0 && At(b) == At(b - 1) ? run + 1 : 1;
                    if (run == 5) score += 3;
                    else if (run > 5) score++;
                }
                for (var b = 0; b + 7 <= Size; b++)
                {
                    if (!Enumerable.Range(0, 7).All(i => At(b + i) == finder[i])) continue;
                    bool Light(int from) => Enumerable.Range(from, 4).All(i => i < 0 || i >= Size || !At(i));
                    if (Light(b - 4)) score += 40;
                    if (Light(b + 7)) score += 40;
                }
            }
        var dark = 0;
        for (var y = 0; y < Size; y++)
            for (var x = 0; x < Size; x++)
            {
                if (_dark[y, x]) dark++;
                if (x > 0 && y > 0 && _dark[y, x] == _dark[y - 1, x] && _dark[y, x] == _dark[y, x - 1] && _dark[y, x] == _dark[y - 1, x - 1]) score += 3;
            }
        return score + (int)(Math.Abs(dark * 20 - Size * Size * 10) / (double)(Size * Size)) * 10;
    }
}
