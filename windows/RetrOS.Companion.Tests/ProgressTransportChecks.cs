using System.IO;
using System.Reflection;
using System.Windows.Threading;
using RetrOS.Companion;

static class ProgressTransportChecks
{
    public static void Run()
    {
        using var receiver=new MissingTransferLoopbackChecks.Receiver{SlowUpload=true,HoldReceipt=true,Theme=ConsolePaletteChecks.Ember()};
        var file=Path.Combine(Path.GetTempPath(),"retros-progress-wire-"+Guid.NewGuid()+".dat");
        using(var output=File.Create(file))output.SetLength(12*1024*1024);
        var window=new MainWindow();
        try {
            window.Model.SelectedDevice=receiver.Device;
            typeof(MainWindow).GetField("token",BindingFlags.Instance|BindingFlags.NonPublic)!.SetValue(window,MissingTransferLoopbackChecks.Receiver.Token);
            window.Model.InventorySupported=true;window.Model.Connected=true;
            Await(window.AddPaths([file],"ps3"));
            var sawSpeed=false;var sawEstimate=false;var sendingUpdates=0;
            window.Model.Meter.PropertyChanged+=(_,e)=>{
                if(e.PropertyName==nameof(TransferMeter.Speed)){if(window.Model.Meter.Speed!="—")sawSpeed=true;if(window.Model.Meter.Phase=="Sending")sendingUpdates++;}
                if(e.PropertyName==nameof(TransferMeter.Remaining) && window.Model.Meter.Remaining.StartsWith("~"))sawEstimate=true;
            };
            var send=window.Send();Pump(()=>receiver.ReceiptWaits>0);
            Check(!send.IsCompleted && window.Model.Meter.VerifiedFiles==0 && window.Model.Meter.Percent<100 && window.Model.Meter.PercentLabel!="100%",
                "real TLS upload waits below 100 percent for the receiver checksum receipt");
            Check(sawSpeed && sawEstimate && sendingUpdates>1,"throttled real transport callbacks display overall speed and remaining time");
            Check(window.Model.Meter.Phase=="Verifying" && window.Model.Meter.Speed=="—" && window.Model.Meter.Remaining=="Verifying…",
                "the real delayed-receipt phase clears speed and numeric ETA");
            receiver.ReleaseReceipt();Await(send);
            Check(window.Model.Meter.Percent==100 && window.Model.Meter.SentBytes==12*1024*1024 && window.Model.Meter.VerifiedFiles==1,
                "real receipt completes aggregate bytes and files accurately");
            Check(receiver.Uploads.Count==1,"overall progress instrumentation does not duplicate uploads");
            Console.WriteLine("All progress transport checks passed over pinned loopback TLS.");
        } finally {window.Model.IsSending=false;window.Close();File.Delete(file);}
    }
    static void Await(Task task){Pump(()=>task.IsCompleted);task.GetAwaiter().GetResult();}
    static void Pump(Func<bool> done)
    {
        var frame=new DispatcherFrame();var start=DateTime.UtcNow;
        var timer=new DispatcherTimer(TimeSpan.FromMilliseconds(10),DispatcherPriority.Background,(_,_)=>{if(done() || (DateTime.UtcNow-start).TotalSeconds>25)frame.Continue=false;},Dispatcher.CurrentDispatcher);
        Dispatcher.PushFrame(frame);timer.Stop();if(!done())throw new TimeoutException("Progress transport test timed out");
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
