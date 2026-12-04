namespace RetrOS.Companion;

/// <summary>Payload rate uses a monotonic recent window. Only receiver acknowledgements complete files.</summary>
public sealed class TransferMeter(TimeProvider? clock=null):Observable
{
    readonly TimeProvider time=clock ?? TimeProvider.System;
    readonly Queue<(double Seconds,long Bytes)> samples=[];
    long ticket,activeTicket,total,verified,activeLength,activeSent,wireBytes,lastByteAt;
    long rateAt;
    double sendingSeconds;
    int files,done,failed,existing;
    string phase="";
    bool running,visible,active;
    public bool Visible=>visible;
    public bool Running=>running;
    public long TotalBytes=>total;
    public long SentBytes=>wireBytes;
    public long VerifiedBytes=>verified;
    public int VerifiedFiles=>done;
    public double Percent=>files>0 && done==files && !running?100:total==0?0:Math.Min(99.9,Math.Clamp((verified+activeSent)*100d/total,0,100));
    public string PercentLabel=>Percent>=100?"100%":$"{Math.Floor(Percent):0}%";
    public string FileSummary=>$"{done} / {files} files verified"+(existing>0?$" · {existing} already present":"")+(failed>0?$" · {failed} need attention":"");
    public string ByteSummary=>$"{Bytes(Math.Min(total,verified+activeSent))} / {Bytes(total)}";
    public string Phase=>phase;
    public double? BytesPerSecond {
        get {
            if(!running || phase!="Sending" || samples.Count<2 || time.GetElapsedTime(lastByteAt).TotalSeconds>2)return null;
            var first=samples.Peek();var elapsed=sendingSeconds-first.Seconds;
            return elapsed>=.5 && wireBytes>first.Bytes?(wireBytes-first.Bytes)/elapsed:null;
        }
    }
    public string Speed=>BytesPerSecond is {} rate?Bytes((long)rate)+"/s":"—";
    public string Remaining {
        get {
            if(!running)return done==files && files>0?"Complete":failed>0?"Needs retry":"Stopped";
            if(failed>0)return "Needs retry";
            if(phase=="Verifying")return "Verifying…";
            if(BytesPerSecond is not {} rate || rate<=0)return phase=="Sending"?"Estimating…":"Checking…";
            var seconds=Math.Max(1,Math.Ceiling((total-verified-activeSent)/rate));
            return seconds>=86400?"> 1 day":seconds>=3600?$"~{(int)(seconds/3600)}h {(int)(seconds%3600/60)}m":seconds>=60?$"~{(int)(seconds/60)}m {(int)(seconds%60)}s":$"~{seconds:0}s";
        }
    }
    public void Start(IEnumerable<long> lengths)
    {
        Reset();var values=lengths.ToArray();total=values.Sum();files=values.Length;visible=true;running=files>0;phase=running?"Checking source":"Nothing to transfer";
        rateAt=time.GetTimestamp();samples.Enqueue((0,0));Notify();
    }
    public long BeginFile(long length){activeTicket=++ticket;active=true;activeLength=length;activeSent=0;phase="Checking source";Notify();return activeTicket;}
    public void Report(long id,long sent,long length,string stage)
    {
        if(!running || !active || id!=activeTicket)return;
        AdvanceRateClock();
        if(length>=0 && length!=activeLength){total+=length-activeLength;activeLength=length;}
        if(stage=="Sending" || stage=="Verifying") {
            var current=Math.Clamp(sent,activeSent,activeLength);var delta=current-activeSent;activeSent=current;
            if(delta>0){wireBytes+=delta;lastByteAt=time.GetTimestamp();}
        }
        phase=stage;Tick();
    }
    public void Acknowledge(long id,long length,bool uploaded)
    {
        if(!running || !active || id!=activeTicket)return;
        AdvanceRateClock();
        if(uploaded && length>activeSent){wireBytes+=length-activeSent;lastByteAt=time.GetTimestamp();}
        total+=length-activeLength;activeLength=length;verified+=length;done++;if(!uploaded)existing++;
        active=false;activeSent=0;phase="Checking source";Notify();
    }
    public void Fail(long id){if(!active || id!=activeTicket)return;AdvanceRateClock();active=false;activeSent=0;failed++;phase="Checking source";Notify();}
    public void Finish(bool cancelled)
    {
        running=false;active=false;activeSent=0;ticket++;phase=cancelled?"Cancelled":failed>0?"Finished with errors":done==files?"Transfer complete":"Stopped";Notify();
    }
    public void Reset(){ticket++;active=false;running=false;visible=false;total=verified=activeSent=wireBytes=0;sendingSeconds=0;rateAt=time.GetTimestamp();files=done=failed=existing=0;phase="";samples.Clear();Notify();}
    public void Tick()
    {
        if(running) {
            AdvanceRateClock();
            // Bucket by active sending time, so tiny files cannot evict the rate baseline.
            if(samples.Count==0 || sendingSeconds-samples.Last().Seconds>=.1)samples.Enqueue((sendingSeconds,wireBytes));
            while(samples.Count>2 && (sendingSeconds-samples.Peek().Seconds>5 || samples.Count>80))samples.Dequeue();
        }
        Notify();
    }
    void AdvanceRateClock(){var now=time.GetTimestamp();if(running && phase=="Sending")sendingSeconds+=time.GetElapsedTime(rateAt,now).TotalSeconds;rateAt=now;}
    static string Bytes(long value)=>value>=1_000_000_000?$"{value/1_000_000_000d:0.00} GB":value>=1_000_000?$"{value/1_000_000d:0.0} MB":value>=1000?$"{value/1000d:0} KB":$"{value} B";
    void Notify(){foreach(var name in new[]{nameof(Visible),nameof(Running),nameof(TotalBytes),nameof(SentBytes),nameof(VerifiedBytes),nameof(VerifiedFiles),nameof(Percent),nameof(PercentLabel),nameof(FileSummary),nameof(ByteSummary),nameof(Phase),nameof(Speed),nameof(Remaining)})Changed(name);}
}
