package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Frame
import java.awt.Rectangle
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.util.concurrent.ConcurrentHashMap

/**
 * Lecture rapide de l'écran par la carte graphique (la « duplication de bureau » de Windows, celle des logiciels
 * d'enregistrement) : quelques millisecondes au lieu d'une vingtaine, et rien à faire tant que l'image ne change pas.
 * Les images restent en mémoire. [open] renvoie null si le PC ne le permet pas : l'app reprend alors la méthode classique.
 */
class FastCapture private constructor(private val width: Int, private val height: Int) {
    private val arena = Arena.ofShared()
    private val info = arena.allocate(48, 8)
    private val out = arena.allocate(ADDRESS)
    private val mapped = arena.allocate(16, 8)
    private val part = arena.allocate(24, 4)
    private var device = MemorySegment.NULL
    private var context = MemorySegment.NULL
    private var duplication = MemorySegment.NULL
    /** Copie de l'écran gardée sur la carte graphique, et zone de passage vers la mémoire. */
    private var kept = MemorySegment.NULL
    private var staging = MemorySegment.NULL
    private var filled = false
    private var closed = false
    /** Nombre d'images différentes vues jusqu'ici. */
    @Volatile var frames = 0L; private set

    /** Attend jusqu'à [wait] ms une nouvelle image. Vrai si l'écran a changé depuis le dernier appel. */
    @Synchronized
    fun refresh(wait: Int): Boolean {
        if (closed) throw Lost()
        val code = call(duplication, 8, ACQUIRE, wait, info, out)
        if (code == TIMEOUT) return false
        if (code < 0) throw Lost()
        val resource = out.get(ADDRESS, 0)
        try {
            // Seule la souris a bougé : l'image est la même.
            if (filled && info.get(JAVA_LONG, 0) == 0L) return false
            val texture = query(resource, TEXTURE)
            callVoid(context, 47, COPY, kept, texture)
            release(texture)
            filled = true
            frames++
            return true
        } finally {
            release(resource)
            call(duplication, 14, PLAIN)
        }
    }

    /** L'image de [zone], en vrais pixels. */
    @Synchronized
    fun read(zone: Rectangle): Frame {
        if (closed) throw Lost()
        if (!filled) refresh(200)
        if (!filled) throw Lost()
        val wanted = zone.intersection(Rectangle(0, 0, width, height))
        if (wanted.isEmpty) throw Lost()
        intArrayOf(wanted.x, wanted.y, 0, wanted.x + wanted.width, wanted.y + wanted.height, 1).forEachIndexed { i, v -> part.setAtIndex(JAVA_INT, i.toLong(), v) }
        callVoid(context, 46, COPY_PART, staging, 0, 0, 0, 0, kept, 0, part)
        if (call(context, 14, MAP, staging, 0, 1, 0, mapped) < 0) throw Lost()
        val pixels = IntArray(wanted.width * wanted.height)
        try {
            val stride = mapped.get(JAVA_INT, 8)
            val data = mapped.get(ADDRESS, 0).reinterpret(stride.toLong() * wanted.height)
            for (y in 0 until wanted.height) MemorySegment.copy(data, JAVA_INT, y.toLong() * stride, pixels, y * wanted.width, wanted.width)
        } finally {
            callVoid(context, 15, UNMAP, staging, 0)
        }
        return Frame(wanted.width, wanted.height, pixels)
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        listOf(staging, kept, duplication, context, device).forEach(::release)
        arena.close()
    }

    private fun texture(usage: Int, bind: Int, cpu: Int): MemorySegment {
        val desc = arena.allocate(44, 4)
        intArrayOf(width, height, 1, 1, 87, 1, 0, usage, bind, cpu, 0).forEachIndexed { i, v -> desc.setAtIndex(JAVA_INT, i.toLong(), v) }
        check(call(device, 5, CREATE_TEXTURE, desc, MemorySegment.NULL, out) >= 0) { "texture" }
        return out.get(ADDRESS, 0)
    }

    /** L'écran a changé de taille, s'est verrouillé... : il faut rouvrir. */
    class Lost : RuntimeException("écran momentanément illisible")

    companion object {
        private const val TIMEOUT = 0x887A0027.toInt()
        private val linker = Linker.nativeLinker()
        private val PLAIN = FunctionDescriptor.of(JAVA_INT, ADDRESS)
        private val ACQUIRE = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS)
        private val TWO = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS)
        private val ONE = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS)
        private val ENUM = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS)
        private val CREATE_TEXTURE = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS)
        private val COPY = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS)
        private val COPY_PART = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS)
        private val MAP = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS)
        private val UNMAP = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT)

        private val handles = ConcurrentHashMap<FunctionDescriptor, java.lang.invoke.MethodHandle>()
        private fun method(target: MemorySegment, index: Int): MemorySegment =
            target.reinterpret(8).get(ADDRESS, 0).reinterpret(8L * (index + 1)).getAtIndex(ADDRESS, index.toLong())
        private fun call(target: MemorySegment, index: Int, type: FunctionDescriptor, vararg values: Any): Int =
            handles.getOrPut(type) { linker.downcallHandle(type) }.invokeWithArguments(method(target, index), target, *values) as Int
        private fun callVoid(target: MemorySegment, index: Int, type: FunctionDescriptor, vararg values: Any) {
            handles.getOrPut(type) { linker.downcallHandle(type) }.invokeWithArguments(method(target, index), target, *values)
        }
        private fun release(target: MemorySegment) { if (target.address() != 0L) call(target, 2, PLAIN) }

        private fun id(text: String): MemorySegment {
            val uuid = java.util.UUID.fromString(text)
            val bytes = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putInt((uuid.mostSignificantBits ushr 32).toInt()).putShort((uuid.mostSignificantBits ushr 16).toShort()).putShort(uuid.mostSignificantBits.toShort())
                .order(java.nio.ByteOrder.BIG_ENDIAN).putLong(uuid.leastSignificantBits).array()
            return Arena.global().allocate(16, 4).also { MemorySegment.copy(bytes, 0, it, JAVA_BYTE, 0, 16) }
        }
        private val FACTORY by lazy { id("770aae78-f26f-4dba-a829-253c83d1b387") }
        private val OUTPUT by lazy { id("00cddea8-939b-4b83-a340-a685226666cc") }
        private val TEXTURE by lazy { id("6f15aaf2-d208-4e89-9ab4-489535d34f9c") }

        private fun query(target: MemorySegment, id: MemorySegment): MemorySegment = Arena.ofConfined().use { arena ->
            val out = arena.allocate(ADDRESS)
            check(call(target, 0, TWO, id, out) >= 0) { "interface" }
            out.get(ADDRESS, 0)
        }

        /** [x] et [y] : coin de l'écran voulu, en vrais pixels. */
        fun open(x: Int, y: Int, width: Int, height: Int): FastCapture? = try {
            Arena.ofConfined().use { arena -> open(arena, x, y, width, height) }
        } catch (error: Throwable) {
            System.err.println("Lecture rapide de l'écran indisponible : $error")
            null
        }

        private fun open(arena: Arena, x: Int, y: Int, width: Int, height: Int): FastCapture? {
            val dxgi = SymbolLookup.libraryLookup("dxgi", Arena.global())
            val d3d = SymbolLookup.libraryLookup("d3d11", Arena.global())
            val out = arena.allocate(ADDRESS)
            val createFactory = linker.downcallHandle(dxgi.find("CreateDXGIFactory1").get(), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
            check(createFactory.invokeWithArguments(FACTORY, out) as Int >= 0) { "factory" }
            val factory = out.get(ADDRESS, 0)
            try {
                for (a in 0 until 8) {
                    if (call(factory, 12, ENUM, a, out) < 0) return null
                    val adapter = out.get(ADDRESS, 0)
                    try {
                        for (o in 0 until 8) {
                            if (call(adapter, 7, ENUM, o, out) < 0) break
                            val output = out.get(ADDRESS, 0)
                            try {
                                val desc = arena.allocate(96, 8)
                                call(output, 7, ONE, desc)
                                val same = desc.get(JAVA_INT, 64) == x && desc.get(JAVA_INT, 68) == y &&
                                    desc.get(JAVA_INT, 72) - x == width && desc.get(JAVA_INT, 76) - y == height
                                if (same && desc.get(JAVA_INT, 84) <= 1) return start(d3d, arena, adapter, output, width, height) // écran non tourné
                            } finally { release(output) }
                        }
                    } finally { release(adapter) }
                }
                return null
            } finally { release(factory) }
        }

        private fun start(d3d: SymbolLookup, arena: Arena, adapter: MemorySegment, output: MemorySegment, width: Int, height: Int): FastCapture {
            val capture = FastCapture(width, height)
            try {
                val device = arena.allocate(ADDRESS); val context = arena.allocate(ADDRESS)
                val create = linker.downcallHandle(d3d.find("D3D11CreateDevice").get(), FunctionDescriptor.of(JAVA_INT,
                    ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS))
                val code = create.invokeWithArguments(adapter, 0, MemorySegment.NULL, 0, MemorySegment.NULL, 0, 7, device, MemorySegment.NULL, context) as Int
                check(code >= 0) { "carte graphique ${Integer.toHexString(code)}" }
                capture.device = device.get(ADDRESS, 0); capture.context = context.get(ADDRESS, 0)
                val screen = query(output, OUTPUT)
                val out = arena.allocate(ADDRESS)
                val opened = try { call(screen, 22, TWO, capture.device, out) } finally { release(screen) }
                check(opened >= 0) { "duplication ${Integer.toHexString(opened)}" }
                capture.duplication = out.get(ADDRESS, 0)
                capture.kept = capture.texture(0, 8, 0)
                capture.staging = capture.texture(3, 0, 0x20000)
                return capture
            } catch (error: Throwable) {
                capture.close()
                throw error
            }
        }
    }
}
