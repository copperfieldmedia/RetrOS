using System.IO;

namespace RetrOS.Companion;

/// <summary>These resources are also packaged in Android. Storage is separate from runtime support.</summary>
public static class SharedCatalog
{
    public static string[] Read(string name)
    {
        using var stream = typeof(SharedCatalog).Assembly.GetManifestResourceStream(name)
            ?? throw new InvalidOperationException($"Missing catalogue: {name}");
        using var reader = new StreamReader(stream);
        return reader.ReadToEnd().Split(['\r', '\n'], StringSplitOptions.RemoveEmptyEntries);
    }
}
