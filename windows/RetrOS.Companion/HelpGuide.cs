using System.IO;
using System.Text.Json;

namespace RetrOS.Companion;

public sealed record GuideLink(string Label, string Url);
public sealed record GuideTopic(string Id, string Section, string Title, string Route, string[] Steps, string[] Related, GuideLink[] Links);
public sealed record HelpGuide(int Version, string[] Setup, GuideTopic[] Topics)
{
    public static HelpGuide Current { get; } = Load();
    private static HelpGuide Load()
    {
        using var resource = typeof(HelpGuide).Assembly.GetManifestResourceStream("help-guide.json");
        return JsonSerializer.Deserialize<HelpGuide>(resource!, new JsonSerializerOptions { PropertyNameCaseInsensitive = true })!;
    }
    public GuideTopic Topic(string id) => Array.Find(Topics, t => t.Id == id)!;
    public IEnumerable<GuideTopic> Search(string query)
    {
        var words = query.Split(' ', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        return Topics.Where(t => words.All(w => (t.Title + " " + t.Section + " " + t.Route + " " + string.Join(" ", t.Steps))
            .Contains(w, StringComparison.OrdinalIgnoreCase)));
    }
}

internal static class SetupProgress
{
    private static readonly string Store = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "RetrOS Companion");
    private static string FileName => Path.Combine(Store, "setup-guide-v1.txt");
    internal static int Read()
    {
        try {
            if (File.Exists(FileName) && int.TryParse(File.ReadAllText(FileName), out var n))
                return Math.Clamp(n, -1, HelpGuide.Current.Setup.Length - 1);
            if (Directory.Exists(Store) && Directory.EnumerateFiles(Store, "*.pair").Any()) return -1;
        } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        return 0;
    }
    internal static void Write(int step)
    {
        try {
            Directory.CreateDirectory(Store);
            var temporary = Path.Combine(Store, Guid.NewGuid().ToString("N") + ".tmp");
            try { File.WriteAllText(temporary, step.ToString()); File.Move(temporary, FileName, true); }
            finally { File.Delete(temporary); }
        } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
    }
}
