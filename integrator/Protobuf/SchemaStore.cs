namespace Integrator.Protobuf;

/// <summary>
/// Loads the schema for a given StarCitizen.exe. The descriptors extracted from the exe
/// are cached under LocalAppData as a standard .protoset (FileDescriptorSet), keyed by the
/// exe's size + last-write time, so later launches skip the ~hundred-megabyte scan — and
/// so the cached file can be inspected or reused (it's the same format the UI exports).
/// </summary>
internal static class SchemaStore
{
    /// <summary>Load the schema for <paramref name="exePath"/>, reporting the .protoset path used.</summary>
    public static Schema Load(string exePath, string cacheDir, out string sourcePath)
    {
        var info = new FileInfo(exePath);
        if (!info.Exists) throw new FileNotFoundException("StarCitizen.exe not found", exePath);

        string cache = Path.Combine(cacheDir,
            $"schema-{info.Length}-{info.LastWriteTimeUtc.Ticks}.protoset");
        sourcePath = cache;

        if (File.Exists(cache))
        {
            try { return LoadFromFile(cache); }
            catch { /* stale or corrupt cache — fall through and re-extract */ }
        }

        List<byte[]> blobs = SchemaExtractor.ExtractBlobs(exePath);
        var schema = SchemaExtractor.BuildSchema(blobs);
        if (!SchemaExtractor.HasTelemetryService(schema))
            throw new InvalidOperationException("This Star Citizen build has no telemetry service in its schema.");

        TryWriteCache(cache, cacheDir, blobs);
        return schema;
    }

    /// <summary>Load the schema from a protobuf FileDescriptorSet (.protoset) file instead
    /// of the exe. Lets a user supply a schema by hand when exe extraction can't.</summary>
    public static Schema LoadFromFile(string protosetPath)
    {
        if (!File.Exists(protosetPath))
            throw new FileNotFoundException("Schema file not found", protosetPath);

        byte[] set = File.ReadAllBytes(protosetPath);
        List<byte[]> blobs = SchemaExtractor.ReadFileDescriptorSet(set);
        Schema schema = SchemaExtractor.BuildSchema(blobs);
        if (!SchemaExtractor.HasTelemetryService(schema))
            throw new InvalidOperationException(
                "Schema file has no telemetry service — not a Star Citizen telemetry protoset?");
        return schema;
    }

    /// <summary>Extract the exe's schema and write it out as a .protoset for later manual use.</summary>
    public static void ExportFromExe(string exePath, string outPath)
    {
        List<byte[]> blobs = SchemaExtractor.ExtractBlobs(exePath);
        if (!SchemaExtractor.HasTelemetryService(SchemaExtractor.BuildSchema(blobs)))
            throw new InvalidOperationException("No telemetry service found in the exe to export.");
        File.WriteAllBytes(outPath, SchemaExtractor.ToFileDescriptorSet(blobs));
    }

    private static void TryWriteCache(string path, string cacheDir, List<byte[]> blobs)
    {
        try
        {
            Directory.CreateDirectory(cacheDir);
            foreach (var old in Directory.GetFiles(cacheDir, "schema-*.protoset"))
                try { File.Delete(old); } catch { /* best effort */ }

            File.WriteAllBytes(path, SchemaExtractor.ToFileDescriptorSet(blobs));
        }
        catch { /* cache is an optimisation; ignore write failures */ }
    }
}
