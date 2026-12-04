using RetrOS.Companion;

static class TransferMeterChecks
{
    public static void Run()
    {
        var clock=new Clock();var meter=new TransferMeter(clock);
        meter.Start([1_000_000L,3_000_000L]);var first=meter.BeginFile(1_000_000);
        meter.Report(first,0,1_000_000,"Sending");
        clock.Advance(2);meter.Report(first,500_000,1_000_000,"Sending");
        Check(meter.Percent==12.5 && meter.SentBytes==500_000 && meter.VerifiedFiles==0 && meter.BytesPerSecond==250_000,"overall bytes weight the missing batch and speed uses monotonic byte deltas");
        meter.Report(first,1_000_000,1_000_000,"Verifying");clock.Advance(30);meter.Tick();
        Check(meter.VerifiedFiles==0 && meter.Speed=="—" && meter.Remaining=="Verifying…","verification delay does not claim success or a fictitious rate/ETA");
        meter.Acknowledge(first,1_000_000,true);var second=meter.BeginFile(3_000_000);
        meter.Report(first,1_000_000,90_000_000,"Sending");
        Check(meter.TotalBytes==4_000_000 && meter.VerifiedFiles==1,"late previous-file callbacks cannot alter the active file");
        meter.Report(second,0,2_000_000,"Checking source");
        Check(meter.TotalBytes==3_000_000 && meter.Speed=="—","opened source length corrects total bytes without treating hashing as transfer");
        clock.Advance(1);meter.Report(second,2_000_000,2_000_000,"Sending");
        Check(meter.Percent<100 && meter.PercentLabel!="100%","all written bytes do not reach 100 percent before acknowledgement");
        meter.Acknowledge(second,2_000_000,true);meter.Finish(false);
        Check(meter.Percent==100 && meter.VerifiedFiles==2 && meter.SentBytes==3_000_000 && meter.Remaining=="Complete","successful receipts complete the aggregate exactly once");
        meter.Start([100L]);var retry=meter.BeginFile(100);meter.Report(second,50,2_000_000,"Sending");
        Check(meter.TotalBytes==100 && meter.SentBytes==0,"callbacks from a previous run cannot corrupt a new run");
        meter.Acknowledge(retry,100,false);meter.Finish(false);
        Check(meter.Percent==100 && meter.SentBytes==0 && meter.FileSummary.Contains("already present"),"a race-verified existing file completes without invented transmitted bytes");
        meter.Start([100L,100L]);first=meter.BeginFile(100);meter.Acknowledge(first,100,true);second=meter.BeginFile(100);
        clock.Advance(1);meter.Report(second,100,100,"Sending");meter.Fail(second);meter.Finish(false);
        Check(meter.Percent==50 && meter.Remaining=="Needs retry" && meter.FileSummary.Contains("1 need attention"),"failed acknowledgement leaves the batch incomplete");
        meter.Start([9_000_000L,1_000_000L]);first=meter.BeginFile(9_000_000);meter.Fail(first);second=meter.BeginFile(1_000_000);meter.Report(second,0,1_000_000,"Sending");clock.Advance(1);meter.Report(second,500_000,1_000_000,"Sending");
        Check(meter.Remaining=="Needs retry","failed files cannot inflate a numeric remaining-time estimate");
        meter.Start([1_000_000L,1_000_000L]);first=meter.BeginFile(1_000_000);meter.Report(first,0,1_000_000,"Sending");clock.Advance(.6);meter.Report(first,600_000,1_000_000,"Sending");meter.Report(first,1_000_000,1_000_000,"Verifying");clock.Advance(30);meter.Tick();meter.Acknowledge(first,1_000_000,true);second=meter.BeginFile(1_000_000);clock.Advance(30);meter.Report(second,0,1_000_000,"Sending");clock.Advance(.4);meter.Report(second,500_000,1_000_000,"Sending");
        Check(meter.BytesPerSecond is >1_000_000 && meter.Remaining.StartsWith("~"),"recent payload speed spans small files while excluding hashing and receipt wait time");
        meter.Start([100L]);first=meter.BeginFile(100);clock.Advance(1);meter.Report(first,50,100,"Sending");
        clock.Advance(3);meter.Tick();
        Check(meter.Speed=="—" && meter.Remaining=="Estimating…","a stalled send clears its stale rate and numeric ETA");
        meter.Finish(true);Check(meter.Percent<100 && meter.Phase=="Cancelled" && meter.Speed=="—","cancellation never fabricates completion");
        meter.Start([0L]);first=meter.BeginFile(0);meter.Report(first,0,0,"Verifying");
        Check(meter.Percent==0,"zero-byte file waits for acknowledgement");meter.Acknowledge(first,0,true);meter.Finish(false);
        Check(meter.Percent==100 && meter.SentBytes==0,"acknowledged zero-byte batch completes without division by zero");
        meter.Start([]);Check(!meter.Running && meter.Phase=="Nothing to transfer" && meter.Speed=="—","all-present selection has no fake rate");
        meter.Start(Enumerable.Repeat(2000L,500));var tinyRate=false;
        for(var i=0;i<500;i++) {
            var id=meter.BeginFile(2000);clock.Advance(.01);meter.Report(id,0,2000,"Sending");
            clock.Advance(.002);meter.Report(id,2000,2000,"Sending");
            if(i>250 && meter.BytesPerSecond is >900_000 && meter.Remaining.StartsWith("~"))tinyRate=true;
            meter.Report(id,2000,2000,"Verifying");meter.Acknowledge(id,2000,true);
        }
        Check(tinyRate,"hundreds of tiny files retain enough active-time history for rate and ETA");
    }
    sealed class Clock:TimeProvider {long now;public override long TimestampFrequency=>TimeSpan.TicksPerSecond;public override long GetTimestamp()=>now;public void Advance(double seconds)=>now+=(long)(seconds*TimeSpan.TicksPerSecond);}
    static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
