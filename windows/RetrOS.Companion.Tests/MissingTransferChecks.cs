using System.IO;
using RetrOS.Companion;

static class MissingTransferChecks
{
    public static async Task Run()
    {
        var root=Path.Combine(Path.GetTempPath(),"retros-missing-"+Guid.NewGuid());Directory.CreateDirectory(root);
        try {
            string Write(string relative) {var path=Path.Combine(root,relative);Directory.CreateDirectory(Path.GetDirectoryName(path)!);File.WriteAllBytes(path,[1,2,3]);return path;}
            var snes=Path.Combine(root,"Roms","SNES");
            Write("Roms/SNES/Existing.zip");Write("Roms/SNES/Different.zip");Write("Roms/SNES/Missing.zip");
            var result=QueueIndexer.Index([snes],[],CancellationToken.None,"snes");
            Check(result.Files.Count==3 && result.Files.All(f=>f.RelativePath.Count(c=>c=='/')==1 && f.RelativePath.StartsWith("snes/")),
                "whole SNES folder merges directly into snes without a second system folder");
            foreach(var destination in SystemFolders.Destinations.Where(d=>d.Id.Length>0)) {
                var path=Write(destination.Id+"/Fixture.dat");
                Check(QueueIndexer.Index([Path.GetDirectoryName(path)!],[],CancellationToken.None,destination.Id).Files.Single().RelativePath==destination.Id+"/Fixture.dat",
                    "whole-folder merge for "+destination.Id);
            }
            Write("Roms/PS1/Doom/Game.cue");Write("Roms/PS1/Doom/Tracks/Track.bin");
            var discs=QueueIndexer.Index([Path.Combine(root,"Roms","PS1")],[],CancellationToken.None,"psx");
            Check(discs.Files.Select(f=>f.RelativePath).Order().SequenceEqual(new[]{"psx/Doom/Game.cue","psx/Doom/Tracks/Track.bin"}),
                "PS1 alias merges at system boundary while retaining disc and track subdirectories");
            var model=new CompanionModel();QueueIndexer.Commit(model.Candidates,result,CancellationToken.None);model.Connected=true;
            async Task Snapshot(params PhoneFile[] files) {await model.Phone.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,files)),CancellationToken.None);}
            await Snapshot(new("SNES/Existing.zip",3),new("snes/Different.zip",20));
            Check(model.Candidates.Count==3 && model.Queue.Single().RelativePath=="snes/Missing.zip" && model.AlreadyPresent==2 && model.DifferentSize==1,
                "existing paths are preserved case-insensitively, with different sizes counted and only missing files queued");
            Check(model.Candidates.All(f=>!f.Done) && !model.PlanSummary.Contains("verified"),"presence skipping never claims checksum verification");
            await Snapshot(result.Files.Select(f=>new PhoneFile(f.RelativePath,f.Length)).ToArray());
            Check(model.Queue.Count==0 && model.Candidates.Count==3 && model.CanSend && model.CanClear,
                "all-present selection keeps candidates and can be rechecked or cleared");
            model.SelectedDevice=new("Other phone","192.0.2.2",43822,new string('b',64));model.Connected=true;
            await Snapshot();
            Check(model.Queue.Count==3 && model.AlreadyPresent==0,"switching phones restores candidates skipped on the previous phone");
            model.Queue[0].Done=true;
            model.Phone.ObserveSession("changed-root");
            Check(model.Queue.Count==3 && model.Queue.All(f=>!f.Done) && model.PlanSummary.Contains("pending"),
                "root/session changes remove completed and skipped assumptions without losing sources");
            model.Phone.ObserveSession("");
            await Snapshot(new("snes/Existing.zip",3),new("snes/Different.zip",3));
            await Snapshot(new PhoneFile("snes/Missing.zip",3));
            Check(model.Queue.Select(f=>f.Title).Order().SequenceEqual(new[]{"Different.zip","Existing.zip"}),
                "a new inventory reconsiders both files added and files deleted since the drop");
            await model.Phone.Refresh(_=>Task.FromException<PhoneSnapshot>(new IOException("interrupted")),CancellationToken.None);
            Check(model.Candidates.Count==3 && model.Queue.Count==3 && model.PlanSummary.Contains("pending"),
                "failed inventory preserves candidates and cannot claim all files are present");
            using(var cancel=new CancellationTokenSource()) {
                cancel.Cancel();try {QueueIndexer.Commit(model.Candidates,result,cancel.Token);throw new Exception("Expected cancellation");}catch(OperationCanceledException) {}
                Check(model.Candidates.Count==3,"cancelled staging does not append a partial selection");
            }
            var full=QueueIndexer.Index([snes],Enumerable.Range(0,QueueIndexer.MaximumFiles).Select(i=>$"snes/{i}.zip"),CancellationToken.None,"snes");
            Check(full.Capped && full.Files.Count==0,"selection cap counts retained candidates even when hidden from the missing queue");
            model.ClearPlan();Check(!model.CanClear && !model.CanSend && model.Candidates.Count==0,"Clear removes hidden candidates as well as the visible queue");
        } finally {Directory.Delete(root,true);}
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
