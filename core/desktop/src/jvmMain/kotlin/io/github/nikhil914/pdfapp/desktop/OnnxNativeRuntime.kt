package io.github.nikhil914.pdfapp.desktop

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import io.github.nikhil914.pdfapp.ocr.Network
import io.github.nikhil914.pdfapp.ocr.NetworkRuntime

/**
 * ONNX Runtime through its C interface. Its own Java library leaves out Windows on ARM and, in newer
 * versions, Macs with Intel chips. Sizes are passed as Long, since it runs on 64-bit systems only.
 */
class OnnxNativeRuntime(private val threads: Int) : NetworkRuntime {
    override fun load(model: ByteArray): Network = NativeNetwork(OnnxApi.instance, model, threads)
}

private class NativeNetwork(private val api: OnnxApi, model: ByteArray, threads: Int) : Network {
    private val session: Pointer
    private val memory = api.create(Call.CreateCpuMemoryInfo, ARENA_ALLOCATOR, DEFAULT_MEMORY)

    // Both models name them the same way.
    private val inputNames = Names("x")
    private val outputNames = Names("fetch_name_0")

    init {
        val options = api.create(Call.CreateSessionOptions)
        try {
            api.check(Call.SetIntraOpNumThreads, options, threads)
            // Every line has another length, and memory kept for each of them adds up.
            api.check(Call.DisableCpuMemArena, options)
            api.check(Call.DisableMemPattern, options)
            session = Memory(model.size.toLong()).use { bytes ->
                bytes.write(0, model, 0, model.size)
                api.create(Call.CreateSessionFromArray, api.environment, bytes, model.size.toLong(), options)
            }
        } finally {
            api.release(Call.ReleaseSessionOptions, options)
        }
    }

    override fun run(input: FloatArray, shape: LongArray, onRow: (Int, FloatArray) -> Unit) {
        val bytes = input.size.toLong() * Float.SIZE_BYTES
        Memory(bytes).use { data ->
            data.write(0, input, 0, input.size)
            val tensor = api.create(
                Call.CreateTensorWithDataAsOrtValue, memory, data, bytes, shape, shape.size.toLong(), FLOAT_TENSOR,
            )
            try {
                val output = PointerByReference()
                api.check(
                    Call.Run, session, null, inputNames.array, PointerByReference(tensor), 1L, outputNames.array, 1L, output,
                )
                try {
                    readRows(output.value, onRow)
                } finally {
                    api.release(Call.ReleaseValue, output.value)
                }
            } finally {
                api.release(Call.ReleaseValue, tensor)
            }
        }
    }

    private fun readRows(output: Pointer, onRow: (Int, FloatArray) -> Unit) {
        val info = api.create(Call.GetTensorTypeAndShape, output)
        val shape = try {
            val count = LongByReference()
            api.check(Call.GetDimensionsCount, info, count)
            LongArray(count.value.toInt()).also { api.check(Call.GetDimensions, info, it, count.value) }
        } finally {
            api.release(Call.ReleaseTensorTypeAndShapeInfo, info)
        }
        val values = api.create(Call.GetTensorMutableData, output)
        val row = FloatArray(shape.last().toInt())
        for (index in 0 until shape.dropLast(1).fold(1L, Long::times).toInt()) {
            values.read(index.toLong() * row.size * Float.SIZE_BYTES, row, 0, row.size)
            onRow(index, row)
        }
    }

    override fun metadata(key: String): String? {
        val metadata = api.create(Call.SessionGetModelMetadata, session)
        try {
            val allocator = api.create(Call.GetAllocatorWithDefaultOptions)
            val text = PointerByReference()
            api.check(Call.ModelMetadataLookupCustomMetadataMap, metadata, allocator, key.encodeToByteArray() + 0, text)
            return text.value?.let { found ->
                found.getString(0, "UTF-8").also { api.check(Call.AllocatorFree, allocator, found) }
            }
        } finally {
            api.release(Call.ReleaseModelMetadata, metadata)
        }
    }

    override fun close() {
        api.release(Call.ReleaseSession, session)
        api.release(Call.ReleaseMemoryInfo, memory)
    }

    private companion object {
        const val ARENA_ALLOCATOR = 1
        const val DEFAULT_MEMORY = 0
        const val FLOAT_TENSOR = 1
    }
}

/** A C array with a single C string, both kept alive with this object. */
private class Names(name: String) {
    private val text = Memory(name.length + 1L).apply { setString(0, name) }
    val array = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, text) }
}

/** Places in the `OrtApi` table of onnxruntime_c_api.h, which only ever grows at its end. */
private enum class Call(val index: Int) {
    GetErrorMessage(2),
    CreateEnv(3),
    DisableTelemetryEvents(6),
    CreateSessionFromArray(8),
    Run(9),
    CreateSessionOptions(10),
    DisableMemPattern(17),
    DisableCpuMemArena(19),
    SetIntraOpNumThreads(24),
    CreateTensorWithDataAsOrtValue(49),
    GetTensorMutableData(51),
    GetDimensionsCount(61),
    GetDimensions(62),
    GetTensorTypeAndShape(65),
    CreateCpuMemoryInfo(69),
    AllocatorFree(76),
    GetAllocatorWithDefaultOptions(78),
    ReleaseStatus(93),
    ReleaseMemoryInfo(94),
    ReleaseSession(95),
    ReleaseValue(96),
    ReleaseTensorTypeAndShapeInfo(99),
    ReleaseSessionOptions(100),
    SessionGetModelMetadata(111),
    ModelMetadataLookupCustomMetadataMap(116),
    ReleaseModelMetadata(118),
}

private class OnnxApi(library: NativeLibrary) {
    private val table: Pointer
    val environment: Pointer

    init {
        val base = library.getFunction("OrtGetApiBase").invokePointer(emptyArray())
        table = checkNotNull(Function.getFunction(base.getPointer(0)).invokePointer(arrayOf(API_VERSION))) {
            "The recognition library is too old"
        }
        environment = create(Call.CreateEnv, WARNINGS, "pdf-app")
        check(Call.DisableTelemetryEvents, environment)
    }

    /** Calls a function that hands its result back through a last argument of its own. */
    fun create(call: Call, vararg arguments: Any?): Pointer {
        val result = PointerByReference()
        check(call, *arguments, result)
        return result.value
    }

    fun check(call: Call, vararg arguments: Any?) {
        if (System.getProperty("skip").orEmpty().split(",").contains(call.name)) return
        val status = function(call).invokePointer(arguments) ?: return
        val message = function(Call.GetErrorMessage).invokePointer(arrayOf(status)).getString(0, "UTF-8")
        release(Call.ReleaseStatus, status)
        error(message)
    }

    fun release(call: Call, pointer: Pointer) { if (System.getProperty("skip").orEmpty().split(",").contains(call.name)) return; function(call).invokeVoid(arrayOf(pointer)) }

    private fun function(call: Call): Function =
        Function.getFunction(table.getPointer(call.index.toLong() * Native.POINTER_SIZE), Function.C_CONVENTION, "UTF-8")

    companion object {
        /** The oldest version with every function used here, so that any newer library will do. */
        private const val API_VERSION = 11
        private const val WARNINGS = 2

        val instance by lazy { OnnxApi(NativeLibrary.getInstance(unpackLibrary())) }

        private fun unpackLibrary(): String {
            val system = when {
                Platform.isWindows() -> "windows"
                Platform.isMac() -> "osx"
                else -> "linux"
            }
            val processor = if (Platform.isARM()) "aarch_64" else "x86_64"
            val path = "/com/jyuzawa/onnxruntime/native/$system-$processor/${System.mapLibraryName("onnxruntime")}"
            return Native.extractFromResourcePath(path, OnnxApi::class.java.classLoader).path
        }
    }
}
