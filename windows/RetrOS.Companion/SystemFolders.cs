using System.IO;

namespace RetrOS.Companion;

public sealed record SystemDestination(string Id,string Label)
{
    public string Icon => Id.Length==0 ? "M2,6 L18,6 M14,2 L18,6 14,10 M18,16 L2,16 M6,12 L2,16 6,20" : "M2,5 L8,5 10,8 20,8 20,19 2,19 Z";
    public string Description => Id.Length==0 ? "Use source folder names" : Label==Id ? "Storage folder" : Label;
    public string DisplayName => Id.Length==0 ? "Automatic" : SystemFolders.Label(Id);
}
public static class SystemFolders
{
    private static readonly IReadOnlyDictionary<string,string> Labels=SharedCatalog.Read("folder-labels.txt").Select(line=>line.Split('|',2)).ToDictionary(p=>p[0],p=>p[1],StringComparer.OrdinalIgnoreCase);
    public static string Label(string name)=>Labels.TryGetValue(name,out var label)?label:name;
    public static string Legacy(string name)=>Labels.FirstOrDefault(p=>p.Value.Equals(name,StringComparison.OrdinalIgnoreCase)).Key ?? name;
    private static readonly string[][] Names = [
        ["nes","Nintendo Entertainment System","Nintendo NES","Famicom"], ["snes","Super Nintendo","Super Nintendo Entertainment System","Super Famicom"],
        ["gb","Game Boy","Nintendo Game Boy"], ["gbc","Game Boy Color","Nintendo Game Boy Color"], ["gba","Game Boy Advance","Nintendo Game Boy Advance"],
        ["n64","Nintendo 64"], ["nds","Nintendo DS"], ["n3ds","Nintendo 3DS","New Nintendo 3DS","Nintendo - Nintendo 3DS","3DS"], ["virtualboy","Virtual Boy"], ["gamecube","Nintendo GameCube","GameCube","GCN","GC"], ["wii","Nintendo Wii"], ["wiiu","Nintendo Wii U","Wii U"], ["sg-1000","SEGA SG-1000","SG1000","Othello Multivision"],
        ["mastersystem","Master System","Sega Master System","SMS"], ["megadrive","Mega Drive","Sega Mega Drive","Genesis","Sega Genesis"], ["gamegear","Game Gear","Sega Game Gear"],
        ["segacd","Sega CD","Mega CD"], ["32x","Sega 32X"], ["saturn","Sega Saturn"], ["dreamcast","Sega Dreamcast"],
        ["psx","PlayStation","PS1","Sony PlayStation","PlayStation 1"], ["ps2","PlayStation 2","Sony PlayStation 2"], ["psp","PlayStation Portable","Sony PSP","Sony PlayStation Portable"],
        ["pcengine","PC Engine","TurboGrafx 16","PCE"], ["pcecd","PC Engine CD","TurboGrafx CD"], ["atari2600","Atari 2600"], ["atari5200","Atari 5200"], ["atari7800","Atari 7800"],
        ["lynx","Atari Lynx"], ["jaguar","Atari Jaguar"], ["neogeo","Neo Geo","NeoGeo AES","NeoGeo MVS"], ["ngp","Neo Geo Pocket","Neo Geo Pocket Color"],
        ["wonderswan","WonderSwan","WonderSwan Color"], ["arcade","Arcade","MAME","FBNeo","FinalBurn Neo"], ["msx","MSX","MSX2"], ["c64","Commodore 64"], ["spectrum","ZX Spectrum"]
    ];
    public static IReadOnlyList<SystemDestination> Destinations {get;} = new[]{new SystemDestination("","Automatic")}
        .Concat(SharedCatalog.Read("rom-folders.txt").Concat(Names.Select(n=>n[0])).Append("unsorted")
            .Distinct(StringComparer.OrdinalIgnoreCase).Order(StringComparer.OrdinalIgnoreCase)
            .Select(id=>new SystemDestination(id,Names.FirstOrDefault(n=>n[0].Equals(id,StringComparison.OrdinalIgnoreCase))?[1] ?? id))).ToArray();
    public static string? Folder(string name) => Destinations.FirstOrDefault(d=>d.Id.Equals(Legacy(name),StringComparison.OrdinalIgnoreCase))?.Id ?? System(name);
    private static string Key(string text)=>new(text.ToLowerInvariant().Where(char.IsLetterOrDigit).ToArray());
    public static string? System(string name)=>Names.FirstOrDefault(n=>n.Any(alias=>Key(alias)==Key(Legacy(name))))?[0];
    public static bool Excluded(string name) {var key=Key(name);return name.StartsWith('.') || global::System.Text.RegularExpressions.Regex.IsMatch(name,"(^|[ _-])bios($|[ _-])",global::System.Text.RegularExpressions.RegexOptions.IgnoreCase) || (key.StartsWith("bios") && System(key[4..])!=null) || (key.EndsWith("bios") && System(key[..^4])!=null) || new[]{"bios","firmware","saves","savestates","screenshots","artwork","covers","thumbnails"}.Contains(key);}
    public static string? Route(string fullPath,string relative,bool single,string destination)
    {
        if(destination.Length>0 && !Destinations.Any(d=>d.Id.Equals(destination,StringComparison.OrdinalIgnoreCase)))
            throw new InvalidOperationException("Choose a destination from the folder list.");
        var ancestors=Path.GetDirectoryName(Path.GetFullPath(fullPath))!.Split(Path.DirectorySeparatorChar,Path.AltDirectorySeparatorChar);
        // BIOS is deliberately opt-in. Other excluded/hidden directories remain excluded.
        if(ancestors.Any(name=>Excluded(name) && !(destination.Equals("BIOS",StringComparison.OrdinalIgnoreCase) && IsBios(name))))return null;
        var segments=relative.Replace('\\','/').Split('/');
        var wrapper=Enumerable.Range(0,Math.Max(0,segments.Length-1)).Where(i=>segments[i].Equals("Roms",StringComparison.OrdinalIgnoreCase)).DefaultIfEmpty(-1).Last();
        if(wrapper>=0)segments=segments.Skip(wrapper+1).ToArray();
        var rootIndex=Array.FindLastIndex(ancestors,s=>s.Equals("Roms",StringComparison.OrdinalIgnoreCase));
        var scope=rootIndex>=0 ? ancestors.Skip(rootIndex+1).ToArray() : segments.Take(segments.Length-1).ToArray();
        var hints=(rootIndex>=0?scope:ancestors).Select(System).Where(x=>x!=null).Distinct(StringComparer.OrdinalIgnoreCase).ToArray();
        if(hints.Length>1)throw new InvalidOperationException("Conflicting system folder names. Rename the nested console-like folder before adding this disc collection; no files were added.");
        var source=scope.Select(Folder).FirstOrDefault(x=>x!=null);
        if(rootIndex<0) {
            // A known console outside the selected game subfolder is stronger than
            // game titles such as Doom/Quake. Generic Desktop/Windows parents are not hints.
            var console=ancestors.Reverse().FirstOrDefault(name=>System(name)!=null);
            if(console!=null && (source==null || System(source)==null))source=Folder(console);
            if(source==null && single)source=ancestors.Reverse().Where(name=>!GenericParent(name)).Select(Folder).FirstOrDefault(x=>x!=null);
        }
        var folder=string.IsNullOrEmpty(destination)?source:Folder(destination);
        if(folder==null && single)folder=Path.GetExtension(fullPath).ToLowerInvariant() switch {
            ".nes" or ".fds"=>"nes", ".sfc" or ".smc"=>"snes", ".gb"=>"gb", ".gbc"=>"gbc", ".gba"=>"gba", ".n64" or ".z64" or ".v64"=>"n64", ".nds"=>"nds",
            ".3ds" or ".3dsx" or ".cia" or ".cci" or ".cxi" or ".bcci" or ".bcxi" or ".zcci" or ".zcxi" or ".z3dsx"=>"n3ds",
            ".md" or ".gen"=>"megadrive", ".sms"=>"mastersystem", ".gg"=>"gamegear", ".wbfs"=>"wii", ".wux" or ".wua" or ".wud" or ".rpx" or ".tmd"=>"wiiu", ".sg" or ".mv"=>"sg-1000", ".cp2"=>"cps2", _=>null};
        folder??="unsorted";
        var boundary=Enumerable.Range(0,Math.Max(0,segments.Length-1)).Where(i=>source!=null && Folder(segments[i])==source).DefaultIfEmpty(-1).First();
        if(boundary>=0)segments=segments.Skip(boundary+1).ToArray();
        var routed=folder+"/"+string.Join('/',segments);
        if(WiiUTitleFile(routed)) return routed;
        var mediaIndex=Array.FindLastIndex(ancestors,s=>s.Equals("guides",StringComparison.OrdinalIgnoreCase));
        if(mediaIndex<0)mediaIndex=Array.FindLastIndex(ancestors,s=>MediaFolders.Contains(s,StringComparer.OrdinalIgnoreCase));
        if(mediaIndex>=0)segments=ancestors.Skip(mediaIndex).Append(Path.GetFileName(fullPath)).ToArray();
        return folder+"/"+string.Join('/',segments);
    }
    internal static readonly string[] MediaFolders = {"images","videos","guides","manuals"};
    internal static bool WiiUTitleFile(string path) {
        var parts=path.Split('/');
        if(parts.Length<3 || System(parts[0])!="wiiu")return false;
        var name=parts[^1].ToLowerInvariant();
        return !name.StartsWith('.') && name!="keys.txt" && (parts.Skip(1).SkipLast(1).Any(s=>s.ToLowerInvariant() is "code" or "content" or "meta") ||
            global::System.Text.RegularExpressions.Regex.IsMatch(name,@"^(?:[0-9a-f]{8}\.(?:app|h3)|title\.(?:tik|cert|tmd))$"));
    }
    internal static bool MediaFile(string path) {
        var parts=path.Split('/');
        if(parts.Length<3)return false;
        var ext=Path.GetExtension(path).ToLowerInvariant();
        var folder=Array.FindIndex(parts,0,parts.Length-1,s=>MediaFolders.Contains(s,StringComparer.OrdinalIgnoreCase));
        if(folder<0)return false;
        if(parts.Length-folder>2) {
            var nested=parts.Skip(folder+1).ToArray();
            return parts[folder].Equals("guides",StringComparison.OrdinalIgnoreCase) && nested.Length<=8 &&
                nested.All(s=>s.Length is >0 and <=180 && !s.StartsWith('.')) &&
                ext is ".html" or ".htm" or ".css" or ".js" or ".json" or ".svg" or ".png" or ".webp" or ".jpg" or ".jpeg" or ".gif" or ".woff" or ".woff2" or ".ttf" or ".pdf";
        }
        return parts[folder].ToLowerInvariant() switch {
            "images"=>ext is ".png" or ".jpg" or ".jpeg" or ".webp", "videos"=>ext is ".mp4" or ".m4v" or ".mkv" or ".webm",
            "manuals"=>ext==".pdf", "guides"=>ext is ".pdf" or ".htm" or ".html", _=>false };
    }
    private static bool GenericParent(string name) => new[]{"desktop","windows","android","pc","emulators","steam","epic","ports"}.Contains(name.ToLowerInvariant());
    private static bool IsBios(string name) => Key(name)=="bios" || global::System.Text.RegularExpressions.Regex.IsMatch(name,"(^|[ _-])bios($|[ _-])",global::System.Text.RegularExpressions.RegexOptions.IgnoreCase)
        || (Key(name).StartsWith("bios") && System(Key(name)[4..])!=null) || (Key(name).EndsWith("bios") && System(Key(name)[..^4])!=null);
}
