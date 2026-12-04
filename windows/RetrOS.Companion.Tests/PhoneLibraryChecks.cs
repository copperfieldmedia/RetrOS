using System.IO;
using RetrOS.Companion;

static class PhoneLibraryChecks
{
    public static async Task Run()
    {
        var file=Path.Combine(Path.GetTempPath(),"retros-presence-"+Guid.NewGuid()+".nes");File.WriteAllBytes(file,[1,2,3]);
        try {
            var clock=new TestClock();var state=new PhoneLibrary(clock);state.SelectDevice("first");
            var queue=new QueueFile(file,"SNES/Test.sfc");
            await state.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,[new("snes/Test.sfc",3),new("psx/Disc/Game.cue",99)])),CancellationToken.None);
            Check(state.IsFresh && state.Files.Count==2 && state.Compare(queue)=="On phone · same size, unverified" && !queue.Done,
                "same path/size stays unverified and queued for checksum comparison");
            Check(state.Compare(new QueueFile(file,"nes/Missing.nes"))=="Not on phone","complete snapshot can report a missing destination");
            await state.Refresh(_=>Task.FromException<PhoneSnapshot>(new IOException("second page failed")),CancellationToken.None);
            Check(!state.IsFresh && state.Files.Count==2 && state.Compare(queue)=="Phone list needs refresh" && state.Status.Contains("Saved list"),
                "failed refresh retains old list explicitly stale and cannot claim missing files");
            var pending=new TaskCompletionSource<PhoneSnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
            var refresh=state.Refresh(_=>pending.Task,CancellationToken.None);
            state.SelectDevice("second");pending.SetResult(new(DateTimeOffset.UtcNow,[new("private/Old.nes",1)]));await refresh;
            Check(!state.IsFresh && !state.HasSnapshot && state.Files.Count==0,"old device result cannot publish after a device switch");
            await state.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,[new("snes/Test.sfc",9)])),CancellationToken.None);
            Check(state.Compare(queue)=="On phone · different size" && !queue.Done,"different-size existing content remains queued for safe conflict checking");
            clock.Advance(TimeSpan.FromMinutes(2));
            Check(!state.IsFresh && state.Expire() && state.Compare(queue)=="Phone list needs refresh","monotonic age expiry disables missing comparisons without disconnecting");
            Check(state.ObserveSession("new-receiver-session") && !state.HasSnapshot && state.Files.Count==0,"same-phone receiver session change clears the old folder inventory");
            await state.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,[new("snes/Test.sfc",9)],"new-receiver-session")),CancellationToken.None);
            Check(state.IsFresh && state.HasSnapshot && state.Files.Count==1,"observing the new post-transfer session before refresh accepts the updated inventory");
            state.Invalidate("Phone disconnected.");
            Check(!state.IsFresh && state.Files.Count==1 && state.Status.Contains("Showing saved list"),"disconnection keeps only a clearly marked saved snapshot");
        } finally {File.Delete(file);}
    }
    sealed class TestClock:TimeProvider {private long now;public override long TimestampFrequency=>TimeSpan.TicksPerSecond;public override long GetTimestamp()=>now;public void Advance(TimeSpan amount)=>now+=amount.Ticks;}
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
