using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;
using System.IO;

namespace RetrOS.Companion;

// Publish an indexed batch in one UI notification. ListBox virtualization then
// creates only visible rows, instead of processing thousands of individual adds.
public sealed class QueueCollection<T> : ObservableCollection<T>
{
    public void Replace(IReadOnlyList<T> values)
    {
        CheckReentrancy();Items.Clear();foreach(var value in values)Items.Add(value);
        OnPropertyChanged(new PropertyChangedEventArgs(nameof(Count)));
        OnPropertyChanged(new PropertyChangedEventArgs("Item[]"));
        OnCollectionChanged(new NotifyCollectionChangedEventArgs(NotifyCollectionChangedAction.Reset));
    }
    public void AddRange(IReadOnlyList<T> items)
    {
        if (items.Count == 0) return;
        CheckReentrancy();
        foreach (var item in items) Items.Add(item);
        OnPropertyChanged(new PropertyChangedEventArgs(nameof(Count)));
        OnPropertyChanged(new PropertyChangedEventArgs("Item[]"));
        OnCollectionChanged(new NotifyCollectionChangedEventArgs(NotifyCollectionChangedAction.Reset));
    }
}

public sealed record QueueIndexResult(IReadOnlyList<QueueFile> Files, int Skipped, bool Capped);

public static class QueueIndexer
{
    public const int MaximumFiles = 10000;
    private static readonly HashSet<string> Extensions = SharedCatalog.Read("transfer-extensions.txt").ToHashSet(StringComparer.OrdinalIgnoreCase);

    // Staging never mutates the live queue. Cancellation discards the whole new
    // batch, including when requested after the worker finishes but before commit.
    public static QueueIndexResult Index(IEnumerable<string> paths, IEnumerable<string> existingPaths, CancellationToken cancellation,string destination="")
    {
        cancellation.ThrowIfCancellationRequested();
        var known = existingPaths.ToHashSet(StringComparer.OrdinalIgnoreCase);
        var capacity = Math.Max(0, MaximumFiles - known.Count);
        var pending = new List<QueueFile>();
        var skipped = 0;
        var capped = false;
        foreach (var path in paths)
        {
            cancellation.ThrowIfCancellationRequested();
            if (pending.Count >= capacity) { capped = true; break; }
            try
            {
                if (Directory.Exists(path))
                {
                    var root = Path.TrimEndingDirectorySeparator(Path.GetFullPath(path));
                    var prefix = Path.GetFileName(root);
                    var target=destination;
                    if(target.Length==0 && (File.Exists(Path.Combine(root,"title.tmd")) ||
                        Directory.Exists(Path.Combine(root,"code")) && Directory.EnumerateFiles(Path.Combine(root,"code"),"*.rpx").Any()))
                        target="wiiu";
                    if (string.IsNullOrEmpty(prefix)) prefix = new DirectoryInfo(root).Name.Trim(':', '\\', '/');
                    var options = new EnumerationOptions { RecurseSubdirectories = true, MaxRecursionDepth = 11, IgnoreInaccessible = true, AttributesToSkip = FileAttributes.ReparsePoint | FileAttributes.System };
                    foreach (var file in Directory.EnumerateFiles(root, "*", options))
                    {
                        cancellation.ThrowIfCancellationRequested();
                        if (pending.Count >= capacity) { capped = true; break; }
                        Add(file, prefix + "/" + Path.GetRelativePath(root, file).Replace('\\', '/'),false,target);
                    }
                }
                else Add(path, Path.GetFileName(path),true,destination);
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException or ArgumentException or System.Security.SecurityException or NotSupportedException) { skipped++; }
        }
        cancellation.ThrowIfCancellationRequested();
        return new(pending, skipped, capped);

        void Add(string file, string relative,bool single,string target)
        {
            cancellation.ThrowIfCancellationRequested();
            var routed=SystemFolders.Route(file,relative,single,target);
            if(routed==null){skipped++;return;}
            relative=routed;
            var mediaPath = relative.Split('/').SkipLast(1).Any(s => SystemFolders.MediaFolders.Contains(s, StringComparer.OrdinalIgnoreCase));
            var accepted = SystemFolders.WiiUTitleFile(relative) || (mediaPath
                ? SystemFolders.MediaFile(relative) : Extensions.Contains(Path.GetExtension(file).TrimStart('.')));
            if (!accepted || known.Contains(relative)) { skipped++; return; }
            try
            {
                if ((File.GetAttributes(file) & FileAttributes.ReparsePoint) != 0 || !ValidPath(relative)) { skipped++; return; }
                var item = new QueueFile(file, relative);
                if(item.Length>64L*1024*1024*1024) { skipped++; return; }
                known.Add(relative);
                pending.Add(item);
            }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException or System.Security.SecurityException) { skipped++; }
        }
    }

    public static bool ValidPath(string path)
    {
        var segments=path.Split('/');
        return path.Length<=512 && segments.Length is >=1 and <=12 && segments.All(s=>
            !string.IsNullOrWhiteSpace(s) && s is not "." and not ".." && !s.EndsWith('.') && !s.EndsWith(' ')
            && s.Length<=180 && global::System.Text.Encoding.UTF8.GetByteCount(s)<=255
            && !s.StartsWith(".retros-part-",StringComparison.OrdinalIgnoreCase)
            && !s.Any(c=>c<32 || c==127 || "\\:<>\"|?*".Contains(c)));
    }

    public static void Commit(QueueCollection<QueueFile> queue, QueueIndexResult result, CancellationToken cancellation)
    {
        cancellation.ThrowIfCancellationRequested();
        queue.AddRange(result.Files);
    }
}
