using System.IO;

namespace RetrOS.Companion;

public sealed record PhoneFile(string Path,long Size)
{
    public string Title=>System.IO.Path.GetFileNameWithoutExtension(Path);
    public string Folder=>Path.Contains('/')?Path.Split('/')[0]:"";
    public string SizeLabel=>Size<1000000?$"{Size/1000d:F0} KB":$"{Size/1000000d:F1} MB";
}
public sealed record PhoneSnapshot(DateTimeOffset Created,IReadOnlyList<PhoneFile> Files,string Session="");

/// <summary>Publishes complete snapshots only; old devices and interrupted refreshes cannot claim missing files.</summary>
public sealed class PhoneLibrary(TimeProvider? time=null) : Observable
{
    public QueueCollection<PhoneFile> Files {get;}=[];
    private Dictionary<string,PhoneFile> byPath=new(StringComparer.OrdinalIgnoreCase);
    private readonly TimeProvider clock=time ?? TimeProvider.System;
    private long freshAt;
    private bool fresh;
    private string session="";
    private string device="";
    private long generation;
    private CancellationTokenSource? operation;
    public bool IsLoading {get;private set;}
    public bool IsFresh {get=>fresh && clock.GetElapsedTime(freshAt)<TimeSpan.FromMinutes(1);private set=>fresh=value;}
    public bool HasSnapshot {get;private set;}
    public DateTimeOffset? Updated {get;private set;}
    public string Status {get;private set;}="Connect your phone to see its files.";
    public void SelectDevice(string key)
    {
        if(key==device)return;
        Invalidate("Connect your phone to see its files.");device=key;session="";HasSnapshot=false;Updated=null;
        byPath.Clear();Files.Replace([]);Notify();
    }
    public bool ObserveSession(string value)
    {
        if(value==session)return false;
        Invalidate("Phone library changed. Refreshing its files.");session=value;
        HasSnapshot=false;Updated=null;byPath.Clear();Files.Replace([]);Notify();return true;
    }
    public bool Expire()
    {
        if(!fresh || IsFresh)return false;
        Invalidate("Phone list is over a minute old.");return true;
    }
    public void Invalidate(string message)
    {
        generation++;operation?.Cancel();IsLoading=false;IsFresh=false;
        Status=HasSnapshot?$"{message} Showing saved list from {Updated:HH:mm}. Refresh to compare.":message;Notify();
    }
    public async Task Refresh(Func<CancellationToken,Task<PhoneSnapshot>> read,CancellationToken lifetime)
    {
        operation?.Cancel();using var stop=CancellationTokenSource.CreateLinkedTokenSource(lifetime);operation=stop;
        stop.CancelAfter(TimeSpan.FromMinutes(3));var ticket=++generation;
        IsLoading=true;IsFresh=false;Status="Reading phone folders…";Notify();
        try {
            var snapshot=await read(stop.Token);
            if(ticket!=generation || stop.IsCancellationRequested)return;
            if(snapshot.Session.Length>0 && snapshot.Session!=session)throw new InvalidDataException("Phone library changed.");
            var index=snapshot.Files.ToDictionary(f=>f.Path,StringComparer.OrdinalIgnoreCase);
            byPath=index;Files.Replace(snapshot.Files);Updated=snapshot.Created.ToLocalTime();HasSnapshot=true;freshAt=clock.GetTimestamp();IsFresh=true;
            Status=$"Updated {Updated:HH:mm} · {Files.Count} files. Existing paths are preserved; new transfers verify checksums.";
        } catch(Exception error) when(error is not OutOfMemoryException) {
            if(ticket!=generation)return;
            IsFresh=false;Status=HasSnapshot?$"Refresh incomplete. Saved list from {Updated:HH:mm}; comparisons unavailable.":"Phone list unavailable. Check receiving and refresh.";
        } finally {
            if(ticket==generation){IsLoading=false;Notify();}if(ReferenceEquals(operation,stop))operation=null;
        }
    }
    public string Compare(QueueFile file)
    {
        if(!IsFresh)return "Phone list needs refresh";
        return byPath.TryGetValue(file.RelativePath,out var other)
            ? other.Size==file.Length?"On phone · same size, unverified":"On phone · different size"
            : "Not on phone";
    }
    private void Notify(){foreach(var name in new[]{nameof(IsLoading),nameof(IsFresh),nameof(HasSnapshot),nameof(Updated),nameof(Status)})Changed(name);}
}
