using System.Collections.Specialized;
using System.Diagnostics;
using System.IO;
using RetrOS.Companion;

static class OfflineChecks
{
    public static async Task Run()
    {
        var fixture = Path.Combine(Path.GetTempPath(), "retros-queue-test-" + Guid.NewGuid());
        Directory.CreateDirectory(fixture);
        try
        {
            var disc = Path.Combine(fixture, "Disc games");
            Directory.CreateDirectory(Path.Combine(disc, "Tracks"));
            var cue = Write(disc, "Game.cue");
            var track = Write(Path.Combine(disc, "Tracks"), "Game.bin");
            Write(disc, "readme.txt");
            var first = Write(fixture, "First.nes");
            var second = Write(fixture, "Second.nes");
            var prior = new QueueFile(first, "Existing/First.nes") { Done = true, Status = "Verified on Android", Percent = 100 };

            var indexed = QueueIndexer.Index([disc, cue, Path.Combine(fixture, "missing.nes")], ["UNSORTED/GAME.CUE"], CancellationToken.None);
            Check(indexed.Files.Select(x => x.RelativePath).Order().SequenceEqual(new[] { "unsorted/Disc games/Game.cue", "unsorted/Disc games/Tracks/Game.bin" }.Order()) && indexed.Skipped == 3,
                "folder indexing preserves disc paths, excludes unsupported files and skips inaccessible/case-insensitive duplicates");
            var psx=Path.Combine(fixture,"Roms","PS1","Disc set");Directory.CreateDirectory(psx);
            var iso=Write(psx,"Game.iso");Write(psx,"Track.bin");Write(psx,"Game.cue");
            var bios=Path.Combine(fixture,"Roms","ps2_bios");Directory.CreateDirectory(bios);Write(bios,"Firmware.bin");
            var routed=QueueIndexer.Index([Path.Combine(fixture,"Roms")],[],CancellationToken.None);
            Check(routed.Files.Count==3 && routed.Files.All(f=>f.RelativePath.StartsWith("psx/Disc set/")) && routed.Skipped==1,"whole library routing strips wrapper, recognises PS1 and excludes BIOS");
            Check(QueueIndexer.Index([iso],[],CancellationToken.None).Files.Single().RelativePath=="psx/Game.iso","single ambiguous image inherits source system");
            Check(QueueIndexer.Index([psx],[],CancellationToken.None,"ps2").Files.All(f=>f.RelativePath.StartsWith("ps2/Disc set/")),"explicit system keeps every disc companion together");
            Check(QueueIndexer.Index([first],[],CancellationToken.None).Files.Single().RelativePath=="nes/First.nes","single unambiguous cartridge uses its format");
            var conflicting=Path.Combine(psx,"PSP");Directory.CreateDirectory(conflicting);Write(conflicting,"Disc.cue");
            var rejected=false;try{QueueIndexer.Index([psx],[],CancellationToken.None,"psx");}catch(InvalidOperationException){rejected=true;}
            Check(rejected,"conflicting system ancestors reject the entire staging batch instead of breaking disc references");

            var catalog=SharedCatalog.Read("rom-folders.txt");
            var wiiTitle=Path.Combine(fixture,"Console test");
            Directory.CreateDirectory(Path.Combine(wiiTitle,"code"));
            Directory.CreateDirectory(Path.Combine(wiiTitle,"content","images"));
            Write(Path.Combine(wiiTitle,"code"),"main.rpx");
            Write(Path.Combine(wiiTitle,"content","images"),"level.pack");
            var wiiFiles=QueueIndexer.Index([wiiTitle],[],CancellationToken.None).Files.Select(f=>f.RelativePath).Order().ToArray();
            Check(wiiFiles.SequenceEqual(new[]{"wiiu/Console test/code/main.rpx","wiiu/Console test/content/images/level.pack"}),
                "Wii U extracted titles keep their boot file and nested game assets when dropped outside a system folder");
            foreach (var suffix in new[] { "3ds", "3dsx", "cia", "cci", "cxi", "bcci", "bcxi", "zcci", "zcxi", "z3dsx" })
            {
                var file = Path.Combine(fixture, $"Portable.{suffix}");
                Check(SystemFolders.Route(file, Path.GetFileName(file), true, "") == $"n3ds/Portable.{suffix}",
                    $"standalone {suffix} routes to Nintendo 3DS");
            }
            Check(SystemFolders.Folder("New Nintendo 3DS") == "n3ds", "new and original 3DS use the same library");
            Check(catalog.Length==191 && SystemFolders.Destinations.Count==199 && catalog.All(name=>SystemFolders.Destinations.Any(d=>d.Id==name)), "all 191 source folders and 198 Android destinations are selectable");
            foreach(var d in SystemFolders.Destinations.Where(d=>d.Id.Length>0))
                Check(QueueIndexer.Index([first],[],CancellationToken.None,d.Id).Files.Single().RelativePath==d.Id+"/First.nes", "explicit destination "+d.Id);
            var expanded=Path.Combine(fixture,"Desktop","Roms");
            foreach(var folder in new[]{"genesis","famicom","ps3","amiga1200","megadrivejp"}) {
                Directory.CreateDirectory(Path.Combine(expanded,folder));Write(Path.Combine(expanded,folder),"Game.chd");
            }
            var library=QueueIndexer.Index([expanded],[],CancellationToken.None);
            Check(library.Files.Count==5 && library.Files.All(f=>f.RelativePath==Path.GetFileName(Path.GetDirectoryName(f.Path))+"/Game.chd"), "whole-library automatic routing preserves exact regional and future folders beneath Desktop");
            var doom=Path.Combine(expanded,"psx","Doom");Directory.CreateDirectory(doom);var doomCue=Write(doom,"Game.cue");Write(doom,"Track.bin");
            Check(QueueIndexer.Index([doom],[],CancellationToken.None).Files.All(f=>f.RelativePath.StartsWith("psx/Doom/")) && QueueIndexer.Index([doomCue],[],CancellationToken.None).Files.Single().RelativePath=="psx/Game.cue", "catalogue-like game subfolder stays with its disc set inside the ROM system boundary");
            Check(QueueIndexer.Index([bios],[],CancellationToken.None,"BIOS").Files.Count==1 && QueueIndexer.Index([bios],[],CancellationToken.None).Files.Count==0,"BIOS requires explicit destination");
            var hidden=Path.Combine(bios,".private");Directory.CreateDirectory(hidden);Write(hidden,"Keep.bin");
            Check(QueueIndexer.Index([hidden],[],CancellationToken.None,"BIOS").Files.Count==0,"explicit BIOS never bypasses hidden directory exclusion");
            Check(new[]{"set/../game.bin","set/.retros-part-test","set/bad?.bin","set/name. ",new string('a',181)+".bin"}.All(p=>!QueueIndexer.ValidPath(p)) && QueueIndexer.ValidPath("ps3/日本語/Game.iso"),"invalid wire paths are rejected before queue commit while Unicode remains valid");
            var desktop=Path.Combine(fixture,"Desktop");Directory.CreateDirectory(desktop);var desktopNes=Write(desktop,"Game.nes");
            Check(QueueIndexer.Index([desktopNes],[],CancellationToken.None).Files.Single().RelativePath=="nes/Game.nes","generic Desktop parent never overrides a clear cartridge format");
            var outside=Path.Combine(fixture,"Collection","psx","Doom");Directory.CreateDirectory(outside);Write(outside,"Game.cue");Write(outside,"Track.bin");
            Check(QueueIndexer.Index([outside],[],CancellationToken.None).Files.All(f=>f.RelativePath.StartsWith("psx/Doom/")),"disc set routing preserves a game title outside a folder named Roms");
            var moreFormats=Path.Combine(fixture,"New formats");Directory.CreateDirectory(moreFormats);
            foreach(var extension in new[]{"3ds","nsp","xci","atr","hdf","d88","wad","vpk","dat","p8","jar"})Write(moreFormats,"Fixture."+extension);
            Write(moreFormats,"Unrelated.exe");
            var more=QueueIndexer.Index([moreFormats],[],CancellationToken.None,"unsorted");
            Check(more.Files.Count==11 && more.Skipped==1,"expanded ROM and BIOS formats accepted without adding arbitrary executables");

            var formats=Path.Combine(fixture,"Audited formats");
            Directory.CreateDirectory(formats);
            var extensions="unf unif swc fig dmg vboy lyx ngpc npc crt sna szx ccd mds dsk cas tap prg cdi".Split(' ');
            foreach(var extension in extensions) Write(formats,"Game."+extension.ToUpperInvariant());
            Write(formats,"Readme.txt");
            var audited=QueueIndexer.Index([formats],[],CancellationToken.None);
            Check(audited.Skipped==1 && audited.Files.Select(file=>Path.GetExtension(file.Path).TrimStart('.').ToLowerInvariant()).Order().SequenceEqual(extensions.Order()),
                "audited cartridge, snapshot, disk, cassette and program formats survive case-insensitive Windows queue indexing");

            using (var cancelled = new CancellationTokenSource())
            {
                cancelled.Cancel();
                var enumerated = false;
                IEnumerable<string> NeverRead() { enumerated = true; yield return first; }
                ExpectCancelled(() => QueueIndexer.Index(NeverRead(), [], cancelled.Token));
                Check(!enumerated, "cancelled indexing never starts source enumeration");
            }

            var queue = new QueueCollection<QueueFile> { prior };
            var changes = 0;
            queue.CollectionChanged += (_, _) => changes++;
            using (var cancelled = new CancellationTokenSource())
            {
                var enumerated = 0;
                IEnumerable<string> CancelMidBatch()
                {
                    enumerated++; yield return first;
                    cancelled.Cancel(); enumerated++; yield return second;
                    throw new Exception("Cancellation must stop enumeration before a third item.");
                }
                var observed = false;
                try
                {
                    var batch = await Task.Run(() => QueueIndexer.Index(CancelMidBatch(), queue.Select(x => x.RelativePath).ToArray(), cancelled.Token));
                    QueueIndexer.Commit(queue, batch, cancelled.Token);
                }
                catch (OperationCanceledException) { observed = true; }
                Check(observed && enumerated == 2 && changes == 0 && queue.Count == 1 && ReferenceEquals(queue[0], prior) && prior.Done && prior.Percent == 100,
                    "cancellation during indexing discards staged files and preserves the verified existing queue");
            }

            var completedBatch = QueueIndexer.Index([first, second], queue.Select(x => x.RelativePath), CancellationToken.None);
            using (var cancelled = new CancellationTokenSource())
            {
                cancelled.Cancel();
                ExpectCancelled(() => QueueIndexer.Commit(queue, completedBatch, cancelled.Token));
                Check(queue.Count == 1 && changes == 0, "cancellation after indexing but before commit leaves the queue unchanged");
            }

            var almostFull = Enumerable.Range(0, QueueIndexer.MaximumFiles - 1).Select(i => $"Existing/{i}.nes");
            var limited = QueueIndexer.Index([first, second], almostFull, CancellationToken.None);
            Check(limited.Capped && limited.Files.Count == 1 && limited.Files[0].Path == first, "indexing respects the remaining capacity of the 10,000-file queue");
            var full = QueueIndexer.Index([first], Enumerable.Range(0, QueueIndexer.MaximumFiles).Select(i => $"Existing/{i}.nes"), CancellationToken.None);
            Check(full.Capped && full.Files.Count == 0, "a full queue adds no more files");

            var largeBatch = Enumerable.Range(0, QueueIndexer.MaximumFiles - 1).Select(i => new QueueFile(second, $"NES/{i}.nes")).ToArray();
            var resetCount = 0;
            var partialObserved = false;
            queue.CollectionChanged += (_, change) => { if (change.Action == NotifyCollectionChangedAction.Reset) resetCount++; if (queue.Count != QueueIndexer.MaximumFiles) partialObserved = true; };
            var watch = Stopwatch.StartNew();
            QueueIndexer.Commit(queue, new(largeBatch, 0, false), CancellationToken.None);
            watch.Stop();
            Check(queue.Count == QueueIndexer.MaximumFiles && changes == 1 && resetCount == 1 && !partialObserved && ReferenceEquals(queue[0], prior),
                "10,000-file queue publishes one complete batch notification and preserves prior entries");
            Console.WriteLine($"INFO queue batch commit: {watch.Elapsed.TotalMilliseconds:F2} ms (collection only; no WPF window opened)");
            QueueIndexer.Commit(queue, new(Array.Empty<QueueFile>(), 0, false), CancellationToken.None);
            Check(changes == 1, "empty batch does not reset selection or raise a collection change");

            var model = new CompanionModel();
            var notified = new HashSet<string>();
            model.PropertyChanged += (_, change) => { if (change.PropertyName != null) notified.Add(change.PropertyName); };
            Check(!model.CanCancel && model.CanEdit, "idle queue editing is enabled and cancellation is disabled");
            model.IsIndexing = true;
            Check(model.CanCancel && !model.CanEdit && !model.CanSend && notified.Contains(nameof(model.CanCancel)), "indexing enables Cancel and disables queue mutation/send");
            model.IsCancelling = true;
            Check(!model.CanCancel && model.CancelLabel == "Cancelling…" && notified.Contains(nameof(model.CancelLabel)), "requested cancellation disables repeated Cancel and reports its pending state");
            model.IsIndexing = false; model.IsCancelling = false; model.IsSending = true;
            Check(model.CanCancel && !model.CanEdit && model.CancelLabel == "Cancel", "active sending exposes cancellation and keeps the queue immutable");
            model.IsSending = false;
            Check(!model.CanCancel && model.CanEdit, "operation completion restores idle button states");
        }
        finally { Directory.Delete(fixture, recursive: true); }
    }

    static string Write(string folder, string name) { var path = Path.Combine(folder, name); File.WriteAllBytes(path, [1, 2, 3]); return path; }
    static void Check(bool condition, string description) { if (!condition) throw new Exception(description); Console.WriteLine("PASS " + description); }
    static void ExpectCancelled(Action action)
    {
        try { action(); }
        catch (OperationCanceledException) { return; }
        throw new Exception("Expected cancellation.");
    }
}
