package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.*
import kotlin.test.*

/** Affiche une capture à l'écran et la lit pour de vrai. Ne regarde que cette zone de l'écran. */
@EnabledIfEnvironmentVariable(named = "PETVALUES_SCREEN_TEST", matches = "1")
class LiveTest {
    @Test fun lectureEnDirect() {
        val image = ImageIO.read(File("../core/src/test/resources/trade.png"))
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane.add(JLabel(ImageIcon(image)))
            game.isAlwaysOnTop = true
            game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60)
            game.isVisible = true
        }
        Thread.sleep(600)
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), config.defaultTransform.scaleX)
        val overlay = LabelOverlay()
        val readings = CountDownLatch(8)
        var last: Reading? = null
        val scanner = LiveScanner(Appraiser(null, PetLibrary(emptyList())).let { a -> { a } }, { listOf(area) }, { true }) { where, reading ->
            last = reading
            if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
            readings.countDown()
        }
        try {
            scanner.start()
            assertTrue(readings.await(20, TimeUnit.SECONDS))
            println("echelle ${area.scale} zone ${area.bounds} etiquettes ${overlay.window.bounds}")
            assertEquals(13, last?.labels?.size)
            assertEquals(Verdict.INCOMPLETE, last?.trade?.verdict)
            val shot = area.capture()
            val out = BufferedImage(shot.width, shot.height, BufferedImage.TYPE_INT_RGB)
            out.setRGB(0, 0, shot.width, shot.height, shot.pixels, 0, shot.width)
            File("build/popup").mkdirs()
            ImageIO.write(out, "png", File("build/popup/direct.png"))
            // Le jeu ferme le trade : combien de temps l'étiquette reste-t-elle ?
            val closed = System.nanoTime()
            SwingUtilities.invokeAndWait { game.contentPane.removeAll(); game.contentPane.background = java.awt.Color.GRAY; game.repaint() }
            while (overlay.window.isVisible && System.nanoTime() - closed < 3_000_000_000) Thread.sleep(5)
            println("etiquettes retirees en ${(System.nanoTime() - closed) / 1_000_000} ms")
            assertFalse(overlay.window.isVisible)
            Thread.sleep((System.getenv("PETVALUES_HOLD_MS") ?: "0").toLong())
        } finally {
            scanner.stop()
            SwingUtilities.invokeAndWait { overlay.window.dispose(); game.dispose() }
        }
    }

    /** Vrai sac qui défile à l'écran : mesure le retard des étiquettes. */
    @Test fun defilementFluide() {
        val image = ImageIO.read(File("../core/src/test/resources/inventaire-gris.png"))
        val rows = image.getSubimage(306, 114, 652, 320)
        val back = java.awt.Color(image.getRGB(308, 113))
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        val moving = java.util.concurrent.atomic.AtomicLong(0)
        fun offset(now: Long): Double { // aller-retour de 280 pixels, 400 par seconde
            val start = moving.get()
            if (start == 0L) return 0.0
            val d = (now - start) / 1e9 * 400 % 560
            return if (d > 280) 560 - d else d
        }
        val drawn = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, Double>>()
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.scale(1 / scale, 1 / scale)
                g.drawImage(image, 0, 0, null)
                g.clipRect(306, 112, 652, 510)
                g.color = back; g.fillRect(306, 112, 652, 510)
                val now = System.nanoTime(); val o = Math.round(offset(now)).toInt()
                for (n in 0..3) g.drawImage(rows, 306, 114 + n * 320 - o, null)
                drawn += now to o.toDouble()
                g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((image.width / scale).toInt(), (image.height / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val ticker = Timer(8) { view.repaint() }
        Thread.sleep(500)
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
        val overlay = LabelOverlay()
        val shown = java.util.concurrent.ConcurrentLinkedQueue<Triple<Long, Int, Int>>()
        val blank = Appraiser(null, PetLibrary(emptyList()))
        val scanner = LiveScanner({ blank }, { listOf(area) }, { true }) { where, reading ->
            if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
            shown += Triple(System.nanoTime(), reading?.labels?.size ?: 0, reading?.labels?.minOfOrNull { it.box.y } ?: 0)
        }
        try {
            scanner.start()
            Thread.sleep(3000)
            assertTrue(shown.last().second >= 6, "immobile : ${shown.last()}")
            SwingUtilities.invokeAndWait { ticker.start(); moving.set(System.nanoTime()) }
            val from = System.nanoTime() + 300_000_000
            Thread.sleep(4000)
            val part = shown.filter { it.first > from }
            val gaps = part.zipWithNext { a, b -> (b.first - a.first) / 1e6 }.sorted()
            // Retard : quand le jeu avait-il dessiné la position que l'étiquette affiche ?
            val history = drawn.toList()
            val base = shown.last { it.first < moving.get() }.third
            val lags = part.mapNotNull { (time, _, y) ->
                history.lastOrNull { it.first <= time && Math.floorMod(Math.round(base - it.second - y), 160).let { d -> d <= 2 || d >= 158 } }?.let { (time - it.first) / 1e6 }
            }.sorted()
            println("defilement : ${part.size / 3.7} affichages/s, ecart median ${gaps[gaps.size / 2]} ms, 95% ${gaps[gaps.size * 95 / 100]} ms")
            println("retard median ${lags[lags.size / 2]} ms, 95% ${lags[lags.size * 95 / 100]} ms ; images sans etiquette : ${part.count { it.second < 6 }}/${part.size}")
            assertTrue(part.count { it.second < 6 } <= part.size / 50)
        } finally {
            scanner.stop(); ticker.stop()
            SwingUtilities.invokeAndWait { overlay.window.dispose(); game.dispose() }
        }
    }

    /** Comme en jeu : sac ouvert, puis trade, puis de nouveau le sac. */
    @Test fun duSacAuTrade() {
        fun load(name: String) = ImageIO.read(File("../core/src/test/resources/$name.png"))
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        var shot = load("inventaire-chapeau")
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                g.scale(1 / scale, 1 / scale)
                g.drawImage(shot, 60, 60, null)
                g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((1420 / scale).toInt(), (840 / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val overlay = LabelOverlay()
        var last: Reading? = null
        val blank = Appraiser(null, PetLibrary(emptyList()))
        val scanner = LiveScanner({ blank }, { listOf(ScreenArea(Robot(), Rectangle(game.location, game.size), scale)) }, { true }) { where, reading ->
            last = reading
            if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
        }
        fun open(name: String): Long {
            SwingUtilities.invokeAndWait { shot = load(name); view.paintImmediately(0, 0, view.width, view.height) }
            val start = System.nanoTime()
            val trade = name.startsWith("trade")
            while (System.nanoTime() - start < 4_000_000_000) {
                val r = last
                if (r != null && (r.trade != null) == trade && r.labels.isNotEmpty() && overlay.window.isVisible) break
                Thread.sleep(10)
            }
            println("$name : ${last?.labels?.size} etiquettes, trade ${last?.trade?.verdict}, ${(System.nanoTime() - start) / 1_000_000} ms")
            Thread.sleep(1200)
            return (System.nanoTime() - start) / 1_000_000 - 1200
        }
        try {
            scanner.start()
            val times = listOf("inventaire-chapeau", "trade-gris", "trade-accepte", "inventaire-chapeau", "trade-accepte").associateWith(::open)
            assertTrue(times.values.all { it < 3000 }, "$times")
        } finally {
            scanner.stop()
            SwingUtilities.invokeAndWait { overlay.window.dispose(); game.dispose() }
        }
    }

    /** Vrai onglet « véhicules » du jeu, puis un autre onglet et retour : les values reviennent aussitôt. */
    @Test fun changementDOnglet() {
        val images = File("../images-pets"); val base = File("../pet.bd")
        if (!images.exists() || !base.exists()) return
        val vehicles = ImageIO.read(File("../core/src/test/resources/sac-vehicules.png"))
        // Le même sac sur l'onglet « jouets », encore vide : les deux boutons échangent leur couleur.
        val toys = BufferedImage(vehicles.width, vehicles.height, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                drawImage(vehicles, 0, 0, null)
                drawImage(vehicles.getSubimage(186, 426, 120, 88), 60, 518, null); drawImage(vehicles.getSubimage(60, 518, 120, 88), 186, 426, null)
                color = java.awt.Color(vehicles.getRGB(487, 400)); fillRect(326, 190, 645, 485)
                dispose()
            }
        }
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        var shot: BufferedImage = vehicles
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                g.scale(1 / scale, 1 / scale); g.drawImage(shot, 60, 60, null); g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((1260 / scale).toInt(), (900 / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val appraiser = Appraiser(DatabaseStore(base.toPath()).load()!!.withFrost(), PetLibrary(emptyList()), catalog = loadCatalog(images.toPath()))
        val overlay = LabelOverlay()
        var last: Reading? = null
        val seen = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val scanner = LiveScanner({ appraiser }, { listOf(ScreenArea(Robot(), Rectangle(game.location, game.size), scale)) }, { true }) { where, reading ->
            last = reading; seen += (reading?.labels?.count { it.value != null } ?: 0) * 100 + (reading?.labels?.size ?: 0)
            if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
        }
        fun show(next: BufferedImage, done: (Reading?) -> Boolean): Long {
            val start = System.nanoTime()
            SwingUtilities.invokeAndWait { shot = next; view.paintImmediately(0, 0, view.width, view.height) }
            while (!done(last) && System.nanoTime() - start < 4_000_000_000) Thread.sleep(2)
            return ((System.nanoTime() - start) / 1_000_000).also { Thread.sleep(500) }
        }
        try {
            scanner.start()
            val first = show(vehicles) { it?.labels?.count { l -> l.value != null } == 9 }
            println("véhicules : ${last?.labels?.map { "${it.box.x},${it.box.y} ${it.pet}" }}")
            seen.clear(); Thread.sleep(1500)
            assertTrue(seen.toSet() == setOf(912), "clignote : $seen")
            val away = show(toys) { it != null && it.types?.contains("toys") == true && it.labels.isEmpty() }
            val back = show(vehicles) { it?.types == setOf("vehicles") && it.labels.count { l -> l.value != null } == 9 }
            println("onglets : ouverture $first ms, autre onglet $away ms, retour $back ms")
            assertEquals(setOf("Daisymobile", "Circus Ball Skates", "Limo", "Offroader", "Bike", "Pizza Unicycle", "Motorcycle", "Standard Roller Skates", "Blue Rider"), last!!.labels.mapNotNull { it.pet }.toSet())
            assertTrue(away < 400 && back < 400, "$away $back")
        } finally {
            scanner.stop()
            SwingUtilities.invokeAndWait { overlay.window.dispose(); game.dispose() }
        }
    }

    /** Vraies values et vraies images : bandeau, puis alerte quand l'autre retire son pet. */
    @Test fun bandeauDuTrade() {
        val database = DatabaseStore(File("../pet.bd").toPath()).load()?.withFrost() ?: return
        val catalog = loadCatalog(File("../images-pets").toPath()) ?: return
        val image = ImageIO.read(File("../core/src/test/resources/trade-accepte.png"))
        val empty = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        empty.createGraphics().apply {
            drawImage(image, 0, 0, null)
            color = java.awt.Color(image.getRGB(850, 480)); fillRect(762, 85, 152, 152); dispose()
        }
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        var shot = image
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                g.scale(1 / scale, 1 / scale)
                g.drawImage(shot, 60, 300, null)
                g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((1420 / scale).toInt(), (1080 / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
        val overlay = LabelOverlay(); val banner = TradeDisplay()
        val appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = catalog)
        val seen = mutableListOf<Pair<TradeSummary?, String?>>()
        val scanner = LiveScanner({ appraiser }, { listOf(area) }, { true }) { where, reading ->
            banner.update(where, reading, ValueSystem.SHARK)
            if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
            val now = banner.last
            if (seen.lastOrNull() != now) seen += now
        }
        fun keep(name: String) {
            val f = area.capture()
            val out = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
            out.setRGB(0, 0, f.width, f.height, f.pixels, 0, f.width)
            File("build/popup").mkdirs(); ImageIO.write(out, "png", File("build/popup/$name.png"))
        }
        try {
            scanner.start()
            Thread.sleep(3000); keep("bandeau-direct")
            val steady = SwingUtilities.invokeAndWait { println("bandeau : $seen") }.let { seen.size }
            assertTrue(steady <= 2, "le bandeau clignote : $seen")
            SwingUtilities.invokeAndWait { shot = empty; view.repaint() }
            Thread.sleep(2000); keep("bandeau-alerte")
            assertEquals("L'autre a retiré Candy Hare", seen.last().second)
            SwingUtilities.invokeAndWait { shot = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB); view.repaint() }
            Thread.sleep(1000)
            assertFalse(banner.window.isVisible)
        } finally {
            scanner.stop()
            SwingUtilities.invokeAndWait { banner.window.dispose(); overlay.window.dispose(); game.dispose() }
        }
    }

    /** Trade ouvert, puis sac par-dessus : les pets qui passent sont en vert, le bandeau reste. */
    @Test fun sacPendantUnTrade() {
        val database = DatabaseStore(File("../pet.bd").toPath()).load()?.withFrost() ?: return
        val images = loadPictures(File("../images-pets").toPath()) ?: return
        fun load(name: String) = ImageIO.read(File("../core/src/test/resources/$name.png"))
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        var shot = load("trade-accepte")
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                g.scale(1 / scale, 1 / scale)
                g.drawImage(shot, 60, 300, null)
                g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((1420 / scale).toInt(), (1140 / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
        val overlay = LabelOverlay(); val banner = TradeDisplay(); val memory = TradeMemory()
        val catalog = Catalog(images.values.toList())
        var appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = catalog)
        var room: Room? = null
        var last: Reading? = null
        val scanner = LiveScanner({ appraiser }, { listOf(area) }, { true }) { where, reading ->
            last = reading
            val waiting = memory.update(reading, System.nanoTime() / 1_000_000)
            room = waiting?.room()
            if (where != null && reading != null) overlay.show(where, reading, room) else overlay.hide()
            banner.update(where, reading, ValueSystem.SHARK, waiting = waiting)
        }
        fun keep(name: String) {
            val f = area.capture()
            val out = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
            out.setRGB(0, 0, f.width, f.height, f.pixels, 0, f.width)
            File("build/popup").mkdirs(); ImageIO.write(out, "png", File("build/popup/$name.png"))
        }
        try {
            scanner.start()
            Thread.sleep(2500); keep("contour")
            assertNotNull(last?.trade)
            SwingUtilities.invokeAndWait { shot = load("inventaire-chapeau"); view.repaint() }
            Thread.sleep(3000); keep("sac-pendant-trade")
            println("sac pendant trade : reste $room, ${last?.labels?.map { it.pet to it.value }}")
            assertNull(last?.trade)
            assertEquals(1.15, assertNotNull(room).left, 1e-6)
            assertTrue(banner.window.isVisible)
            assertTrue(last!!.labels.count { it.value != null } >= 6)
            // Le clic à cet endroit va au jeu, pas à nos étiquettes ni au bandeau.
            for (window in listOf(overlay.window, banner.window)) {
                val b = window.bounds
                assertEquals(false, receivesClick(window, (b.centerX * scale).toInt(), (b.centerY * scale).toInt()), window.title)
            }
            // Recharger dix fois : les étiquettes ne disparaissent jamais.
            val before = last!!.labels.map { it.box to it.value }.toSet()
            repeat(10) {
                appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = catalog)
                val until = System.nanoTime() + 200_000_000
                while (System.nanoTime() < until) { assertEquals(before, last?.labels?.map { it.box to it.value }?.toSet(), "recharge $it"); assertTrue(overlay.window.isVisible); Thread.sleep(3) }
            }
        } finally {
            scanner.stop()
            SwingUtilities.invokeAndWait { banner.window.dispose(); overlay.window.dispose(); game.dispose() }
        }
    }

    /** Le crayon, comme le joueur : vrai clic sur un objet du sac, nouvelle value au clavier, Entrée. */
    @Test fun crayonAvecUnVraiClic() {
        val database = DatabaseStore(File("../pet.bd").toPath()).load()?.withFrost() ?: return
        val images = loadPictures(File("../images-pets").toPath()) ?: return
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        for (name in listOf("inventaire-chapeau", "sac-vehicules")) {
            val shot = ImageIO.read(File("../core/src/test/resources/$name.png"))
            var clicksInGame = 0
            val view = object : JComponent() {
                override fun paintComponent(graphics: java.awt.Graphics) {
                    val g = graphics.create() as java.awt.Graphics2D
                    g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                    g.scale(1 / scale, 1 / scale); g.drawImage(shot, 60, 60, null); g.dispose()
                }
            }.apply { preferredSize = java.awt.Dimension(((shot.width + 120) / scale).toInt(), ((shot.height + 120) / scale).toInt()) }
            view.addMouseListener(object : java.awt.event.MouseAdapter() { override fun mousePressed(e: java.awt.event.MouseEvent) { clicksInGame++ } })
            val game = JWindow()
            SwingUtilities.invokeAndWait {
                game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
                game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
            }
            val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
            val overlay = LabelOverlay()
            val appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = Catalog(images.values.toList()))
            var current: Pair<ScreenArea, Reading>? = null
            val scanner = LiveScanner({ appraiser }, { listOf(area) }, { true }, isGame = ::showsRoblox) { where, reading ->
                current = if (where != null && reading != null) where to reading else null
                if (where != null && reading != null) overlay.show(where, reading) else overlay.hide()
            }
            var window: javax.swing.JFrame? = null
            var saved: Correction? = null
            var picker: PetPicker? = null
            val robot = Robot()
            val mouse = java.awt.MouseInfo.getPointerInfo().location
            try {
                scanner.start(); Thread.sleep(2500)
                SwingUtilities.invokeAndWait {
                    picker = PetPicker({ current }) { slot ->
                        window = EditWindow.open(slot!!, BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB), database, ValueSystem.SHARK, Rectangle(200, 200, 70, 70), {}) { saved = it }
                    }
                    assertTrue(picker!!.start())
                }
                Thread.sleep(600)
                assertTrue(picker!!.active, "$name : le choix est resté ouvert")
                val reading = current!!.second
                val slot = (if (reading.petsTab) reading.labels else reading.labels.filter { it.value == null }).first { it.box.bottom < (reading.grid?.zone?.bottom ?: 0) }
                robot.mouseMove(area.bounds.x + (slot.box.centerX / scale).toInt(), area.bounds.y + (slot.box.centerY / scale).toInt())
                Thread.sleep(250)
                robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
                Thread.sleep(700)
                assertEquals(0, clicksInGame, "$name : le clic ne va pas dans le jeu")
                val open = assertNotNull(window, "$name : la fenêtre s'ouvre")
                assertEquals(true, hasKeyboard(open), "$name : elle a le clavier")
                val field = open.focusOwner as? javax.swing.JTextField
                println("crayon $name : ${slot.pet} ${slot.value}, curseur dans ${field?.name}")
                SwingUtilities.invokeAndWait { fun fill(c: java.awt.Component) { if (c is javax.swing.JTextField && c.name == "nom" && c.text.isEmpty()) c.text = "Zorglub"; (c as? java.awt.Container)?.components?.forEach(::fill) }; fill(open.contentPane)
                    fun focus(c: java.awt.Component) { if (c is javax.swing.JTextField && c.name == "value") { c.requestFocusInWindow(); c.selectAll() }; (c as? java.awt.Container)?.components?.forEach(::focus) }; focus(open.contentPane) }
                Thread.sleep(100)
                for (key in listOf(java.awt.event.KeyEvent.VK_NUMPAD4, java.awt.event.KeyEvent.VK_NUMPAD2, java.awt.event.KeyEvent.VK_ENTER)) { robot.keyPress(key); robot.keyRelease(key); Thread.sleep(40) }
                Thread.sleep(600)
                assertEquals(42.0, assertNotNull(saved, "$name : enregistré").shark)
                assertFalse(open.isDisplayable, "$name : la fenêtre se ferme")
            } finally {
                scanner.stop(); robot.mouseMove(mouse.x, mouse.y)
                SwingUtilities.invokeAndWait { picker?.stop(); window?.dispose(); overlay.window.dispose(); game.dispose() }
            }
        }
    }

    /** Ton pet est seul dans le trade et le reflet passe sur le « + » : rien ne change. Puis le sac s'ouvre : tout est rouge. */
    @Test fun refletPendantUnTrade() {
        val database = DatabaseStore(File("../pet.bd").toPath()).load()?.withFrost() ?: return
        val images = loadPictures(File("../images-pets").toPath()) ?: return
        val empty = ImageIO.read(File("../core/src/test/resources/trade-reflet.png"))
        fun trade(shine: Int): BufferedImage = BufferedImage(empty.width, empty.height, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                drawImage(empty, 0, 0, null)
                val plus = empty.getSubimage(72, 172, 152, 152)
                drawImage(plus, 236, 172, null)
                color = java.awt.Color(0x4CC855); fillRect(244, 180, 136, 118) // sans reflet
                if (shine >= 0) { color = java.awt.Color(255, 255, 255, 150); clipRect(236, 172, 152, 136); fillPolygon(intArrayOf(shine, shine + 50, shine + 10, shine - 40), intArrayOf(172, 172, 308, 308), 4); clip = null }
                color = java.awt.Color.WHITE; fillRect(277, 238, 70, 16); fillRect(304, 212, 16, 70)
                fillRoundRect(72, 172, 152, 152, 18, 18)
                val pet = BufferedImage(72, 72, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 72, 72, images.getValue("Shadow Dragon Ducky").pixels, 0, 72) }
                drawImage(pet, 81, 181, 134, 134, null)
                dispose()
            }
        }
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        val frames = listOf(-1, -1, 230, 260, 290, 320, 350, 380, -1, -1).map(::trade)
        val bag = ImageIO.read(File("../core/src/test/resources/inventaire-chapeau.png"))
        var shot = frames[0]
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                g.scale(1 / scale, 1 / scale); g.drawImage(shot, 40, 160, null); g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((1420 / scale).toInt(), (960 / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
        val overlay = LabelOverlay(); val banner = TradeDisplay(); val memory = TradeMemory()
        val appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = Catalog(images.values.toList()))
        val seen = java.util.concurrent.ConcurrentLinkedQueue<String>()
        var room: Room? = null
        val scanner = LiveScanner({ appraiser }, { listOf(area) }, { true }) { where, reading ->
            val waiting = memory.update(reading, System.nanoTime() / 1_000_000)
            room = waiting?.room()
            if (where != null && reading != null) overlay.show(where, reading, room) else overlay.hide()
            banner.update(where, reading, ValueSystem.SHARK, waiting = waiting)
            seen += "${reading?.trade?.verdict} ${reading?.labels?.map { it.value }}"
        }
        var i = 0
        val shine = Timer(70) { shot = frames[i++ % frames.size]; view.repaint() }
        fun keep(name: String) {
            val f = area.capture()
            val out = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
            out.setRGB(0, 0, f.width, f.height, f.pixels, 0, f.width)
            File("build/popup").mkdirs(); ImageIO.write(out, "png", File("build/popup/$name.png"))
        }
        try {
            SwingUtilities.invokeAndWait { shine.start() }
            scanner.start(); Thread.sleep(1500)
            seen.clear(); Thread.sleep(3000); keep("reflet")
            println("reflet : ${seen.toSet()}")
            assertEquals(setOf("LOSE [0.36]"), seen.toSet())
            SwingUtilities.invokeAndWait { shine.stop(); shot = bag; view.repaint() }
            Thread.sleep(2500); keep("sac-negatif")
            assertEquals(Fit.BAD, assertNotNull(room).of(0.01))
        } finally {
            shine.stop(); scanner.stop()
            SwingUtilities.invokeAndWait { banner.window.dispose(); overlay.window.dispose(); game.dispose() }
        }
    }

    /** Une bulle cache un moment la séparation des deux grilles : rien ne disparaît. */
    @Test fun tradeCacheUnInstant() {
        val image = ImageIO.read(File("../core/src/test/resources/trade-accepte.png"))
        val hidden = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        hidden.createGraphics().apply {
            drawImage(image, 0, 0, null); color = java.awt.Color.WHITE
            fillRect(image.width * 3 / 10, 0, image.width / 10, image.height); fillRect(image.width * 7 / 10, 0, image.width / 10, image.height); dispose()
        }
        val config = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val scale = config.defaultTransform.scaleX
        var shot = image
        val view = object : JComponent() {
            override fun paintComponent(graphics: java.awt.Graphics) {
                val g = graphics.create() as java.awt.Graphics2D
                g.scale(1 / scale, 1 / scale); g.drawImage(shot, 0, 0, null); g.dispose()
            }
        }.apply { preferredSize = java.awt.Dimension((image.width / scale).toInt(), (image.height / scale).toInt()) }
        val game = JWindow()
        SwingUtilities.invokeAndWait {
            game.contentPane = view; game.isAlwaysOnTop = true; game.pack()
            game.setLocation(config.bounds.x + 60, config.bounds.y + 60); game.isVisible = true
        }
        val area = ScreenArea(Robot(), Rectangle(game.location, game.size), scale)
        val blank = Appraiser(null, PetLibrary(emptyList()))
        val counts = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val scanner = LiveScanner({ blank }, { listOf(area) }, { true }) { _, reading -> counts += reading?.labels?.size ?: 0 }
        try {
            scanner.start(); Thread.sleep(2000)
            val steady = counts.last(); assertTrue(steady > 0); counts.clear()
            SwingUtilities.invokeAndWait { shot = hidden; view.repaint() }
            Thread.sleep(1500)
            val during = counts.toList()
            println("trade caché : ${during.toSet()}")
            assertTrue(during.isNotEmpty() && during.none { it == 0 }, "$during")
            SwingUtilities.invokeAndWait { shot = image; view.repaint() }
            Thread.sleep(700)
            assertEquals(steady, counts.last())
        } finally {
            scanner.stop(); SwingUtilities.invokeAndWait { game.dispose() }
        }
    }

    @Test fun vitesseSurGrandEcran() {
        val small = ImageIO.read(File("../core/src/test/resources/trade.png"))
        val big = BufferedImage(2560, 1440, BufferedImage.TYPE_INT_RGB)
        big.createGraphics().apply { drawImage(small, 300, 100, 1908, 1164, null); dispose() }
        val frame = Frame(2560, 1440, big.getRGB(0, 0, 2560, 1440, null, 0, 2560))
        val appraiser = Appraiser(null, PetLibrary(emptyList()))
        repeat(5) { appraiser.read(frame) }
        val start = System.nanoTime()
        repeat(5) { assertNotNull(appraiser.read(frame)) }
        println("lecture 2560x1440 : ${(System.nanoTime() - start) / 5_000_000} ms")
    }
}
