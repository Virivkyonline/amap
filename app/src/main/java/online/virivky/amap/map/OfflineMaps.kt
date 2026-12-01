package online.virivky.amap.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import online.virivky.amap.data.Settings
import online.virivky.amap.data.TravelMode
import online.virivky.amap.geo.Geo
import online.virivky.amap.nav.NavigationController
import online.virivky.amap.nav.NavigationController.Phase
import online.virivky.amap.nav.Route
import online.virivky.amap.net.Http
import online.virivky.amap.util.Bg
import online.virivky.amap.util.CarLog
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineGeometryRegionDefinition
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.tan

/**
 * Mapa bez internetu: stiahnuté kraje či celé Slovensko a automaticky uložená mapa pozdĺž trasy.
 *
 * Mapa sa sťahuje do databázy MapLibre (dlaždice OpenFreeMap a písma), odkiaľ ju mapa berie, keď nie je
 * internet. Štýl na stiahnutie podáva sama aplikácia (vlastná adresa obslúžená v OkHttp), takže sa stiahnu
 * presne zdroje, ktoré mapa používa. OpenFreeMap zostavuje mapu každý týždeň s inými adresami dlaždíc:
 * stiahnuté kraje sa na Wi-Fi samy aktualizujú a bez internetu sa mapa prepne na adresy stiahnutej verzie.
 * Len z hlavného vlákna.
 */
object OfflineMaps {
    /** Oblasť na stiahnutie: obdĺžniky (juh, západ, sever, východ). */
    class Area(val id: String, val name: String, val boxes: List<DoubleArray>) {
        /** Približná veľkosť v MB (počet dlaždíc × priemerná veľkosť). */
        val estimateMb: Long by lazy { (boxes.sumOf { tileCount(it, AREA_MIN_ZOOM, MAX_ZOOM) } * AVG_TILE_KB / 1024.0).roundToLong() }
    }

    /** Stav stiahnutej oblasti pre zobrazenie. */
    sealed class State {
        object None : State()
        class Downloading(val percent: Int, val bytes: Long, val waiting: Boolean) : State()
        class Done(val bytes: Long, val outdated: Boolean) : State()
    }

    fun interface Listener {
        fun onOfflineMapsChanged()
    }

    /** Štýl na stiahnutie (podáva ho aplikácia sama) a popis zdroja dlaždíc OpenFreeMap. */
    private const val STYLE_HOST = "lech-map.offline"
    private const val STYLE_URL = "https://$STYLE_HOST/style.json"
    private const val TILEJSON = "https://tiles.openfreemap.org/planet"

    private const val AREA_MIN_ZOOM = 5.0
    private const val ROUTE_MIN_ZOOM = 8.0
    /** Dlaždice OpenFreeMap majú najviac priblíženie 14 (ďalej ich mapa len zväčšuje). */
    private const val MAX_ZOOM = 14.0
    /** Priemerná veľkosť dlaždice na odhad (vidiek menej, mestá viac). */
    private const val AVG_TILE_KB = 16.0
    /** Šírka pásu pozdĺž trasy na každú stranu. */
    private const val ROUTE_SIDE_M = 800.0
    private const val ROUTE_MAX_KM = 800.0
    private const val UPDATE_CHECK_MS = 6 * 60 * 60_000L

    val areas: List<Area> = run {
        val kraje = listOf(
            Area("BA", "Bratislavský kraj", listOf(doubleArrayOf(47.95, 16.83, 48.58, 17.55))),
            Area("TT", "Trnavský kraj", listOf(doubleArrayOf(47.75, 16.95, 48.85, 18.05))),
            Area("TN", "Trenčiansky kraj", listOf(doubleArrayOf(48.40, 17.55, 49.35, 18.95))),
            Area("NR", "Nitriansky kraj", listOf(doubleArrayOf(47.73, 17.70, 48.65, 19.00))),
            Area("ZA", "Žilinský kraj", listOf(doubleArrayOf(48.85, 18.30, 49.62, 19.95))),
            Area("BB", "Banskobystrický kraj", listOf(doubleArrayOf(47.95, 18.70, 49.05, 20.30))),
            Area("PO", "Prešovský kraj", listOf(doubleArrayOf(48.70, 20.05, 49.62, 22.57))),
            Area("KE", "Košický kraj", listOf(doubleArrayOf(48.35, 20.20, 49.05, 22.40))),
        )
        listOf(Area("SK", "Celé Slovensko", kraje.flatMap { it.boxes })) + kraje
    }

    private lateinit var app: Context
    private var manager: OfflineManager? = null
    private val listeners = CopyOnWriteArraySet<Listener>()

    private class Pack(val region: OfflineRegion, val meta: JSONObject) {
        val kind: String get() = meta.optString("kind")
        val areaId: String get() = meta.optString("area")
        val build: String get() = meta.optString("build")
        val at: Long get() = meta.optLong("at")
        var status: OfflineRegionStatus? = null
        var waiting = false
        val complete: Boolean get() = status?.isComplete == true
    }

    private val packs = ArrayList<Pack>()

    /** Je internet (overené pripojenie) a či je neobmedzený (Wi-Fi). */
    var online = true
        private set
    var unmetered = false
        private set

    /** Aktuálna verzia mapy OpenFreeMap (šablóna adries dlaždíc), ak sa ju podarilo zistiť. */
    var currentBuild: String? = null
        private set
    private var checkedAt = 0L
    private var lastRoute: Route? = null
    private var notifyPosted = false

    fun init(context: Context) {
        app = context.applicationContext
        installStyleServer()
        watchNetwork()
        manager = try {
            OfflineManager.getInstance(app)
        } catch (e: Exception) {
            CarLog.error("offline mapa", e)
            null
        }
        reload {
            // Nedokončené kraje pokračujú, staré a nedokončené mapy trás preč.
            for (pack in packs.toList()) {
                if (pack.kind == KIND_ROUTE && (!pack.complete || System.currentTimeMillis() - pack.at > 3 * 24 * 3600_000L)) {
                    delete(pack)
                } else if (pack.kind == KIND_AREA && !pack.complete) {
                    start(pack)
                }
            }
            checkUpdates()
        }
        NavigationController.addListener { onNavigation() }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun state(area: Area): State {
        val mine = packs.filter { it.kind == KIND_AREA && it.areaId == area.id }
        val done = mine.filter { it.complete }.maxByOrNull { it.at }
        val running = mine.filter { !it.complete }.maxByOrNull { it.at }
        if (running != null && done == null) {
            val s = running.status
            val required = max(1L, s?.requiredResourceCount ?: 1L)
            val percent = ((s?.completedResourceCount ?: 0L) * 100 / required).toInt().coerceIn(0, 99)
            return State.Downloading(percent, s?.completedResourceSize ?: 0L, running.waiting || !online)
        }
        if (done != null) {
            val outdated = running != null || (currentBuild != null && done.build != currentBuild)
            return State.Done(done.status?.completedResourceSize ?: 0L, outdated)
        }
        return State.None
    }

    /** Spolu v telefóne (stiahnuté kraje aj mapy trás) v bajtoch. */
    val totalBytes: Long
        get() = packs.sumOf { it.status?.completedResourceSize ?: 0L }

    /** Stiahne oblasť (alebo dokončí rozbehnuté sťahovanie). */
    fun download(area: Area, done: (String?) -> Unit = {}) {
        if (packs.any { it.kind == KIND_AREA && it.areaId == area.id && !it.complete }) return done(null)
        Bg.run({ fetchBuild() }) { result ->
            val build = result.getOrNull()
            if (build == null) {
                done("Nepodarilo sa spojiť s mapovým serverom. Skontrolujte internet.")
                return@run
            }
            create(KIND_AREA, area.id, area.name, build, areaGeometry(area), AREA_MIN_ZOOM, done)
        }
    }

    /** Vymaže stiahnutú oblasť (aj rozbehnuté sťahovanie). */
    fun delete(area: Area) {
        packs.filter { it.kind == KIND_AREA && it.areaId == area.id }.forEach { delete(it) }
    }

    /**
     * Bez internetu: adresy dlaždíc stiahnutej verzie mapy, ak sa líšia od aktuálnej (mapa si ich inak
     * podľa popisu OpenFreeMap pýta z novej verzie, ktorá v telefóne nie je). Null = netreba.
     */
    fun offlineTiles(): String? {
        if (online) return null
        val complete = packs.filter { it.complete && it.build.isNotEmpty() }
        val pack = complete.filter { it.kind == KIND_AREA }.maxByOrNull { it.at }
            ?: complete.maxByOrNull { it.at }
            ?: return null
        return pack.build.takeIf { it != currentBuild }
    }

    /** Počas navigácie autom uloží mapu pozdĺž novej trasy (po prepočte chvíľu počká na ďalší). */
    private fun onNavigation() {
        val nav = NavigationController
        val route = nav.route ?: return
        if (nav.phase != Phase.NAVIGATING || route === lastRoute) return
        if (nav.travelMode != TravelMode.CAR || route.direct || !Settings.offlineRoute) return
        if (route.distance < 2000 || route.distance > ROUTE_MAX_KM * 1000) return
        lastRoute = route
        Bg.main.postDelayed({
            if (lastRoute === route && NavigationController.route === route && online) saveRoute(route)
        }, 5000)
    }

    private fun saveRoute(route: Route) {
        Bg.run({ fetchBuild() }) { result ->
            val build = result.getOrNull() ?: return@run
            create(KIND_ROUTE, "", "Trasa", build, routeGeometry(route), ROUTE_MIN_ZOOM) {}
        }
    }

    /** Raz za čas zistí novú verziu mapy; stiahnuté kraje na Wi-Fi aktualizuje. */
    private fun checkUpdates() {
        val now = System.currentTimeMillis()
        if (!online || now - checkedAt < UPDATE_CHECK_MS) return
        checkedAt = now
        Bg.run({ fetchBuild() }) { result ->
            val build = result.getOrNull()
            if (build == null) {
                // Skúsime znova pri ďalšom pripojení.
                checkedAt = 0L
                return@run
            }
            currentBuild = build
            if (unmetered) {
                for (area in areas) {
                    val mine = packs.filter { it.kind == KIND_AREA && it.areaId == area.id }
                    val done = mine.filter { it.complete }.maxByOrNull { it.at } ?: continue
                    if (done.build != build && mine.none { !it.complete }) download(area)
                }
            }
            changed()
        }
    }

    private fun fetchBuild(): String =
        JSONObject(Http.getString(TILEJSON)).getJSONArray("tiles").getString(0)

    private fun create(kind: String, areaId: String, name: String, build: String, geometry: Geometry, minZoom: Double, done: (String?) -> Unit) {
        val m = manager ?: return done("Mapa bez internetu nie je dostupná.")
        val meta = JSONObject().put("kind", kind).put("area", areaId).put("name", name).put("build", build)
            .put("at", System.currentTimeMillis())
        val ratio = app.resources.displayMetrics.density
        val definition = OfflineGeometryRegionDefinition(STYLE_URL, geometry, minZoom, MAX_ZOOM, ratio, false)
        m.createOfflineRegion(definition, meta.toString().toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                val pack = Pack(offlineRegion, meta)
                packs.add(pack)
                start(pack)
                changed()
                done(null)
            }

            override fun onError(error: String) {
                CarLog.add("Mapa bez internetu: $error")
                done("Sťahovanie sa nepodarilo spustiť: $error")
            }
        })
    }

    private fun start(pack: Pack) {
        pack.region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                pack.status = status
                pack.waiting = false
                if (status.isComplete) {
                    pack.region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    finished(pack)
                }
                changed()
            }

            override fun onError(error: OfflineRegionError) {
                // Bez spojenia MapLibre počká a pokračuje, keď sa internet vráti.
                pack.waiting = error.reason == OfflineRegionError.REASON_CONNECTION
                changed()
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {}
        })
        pack.region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    /** Dokončená mapa nahradí staršiu verziu tej istej oblasti (a mapa trasy predošlú trasu). */
    private fun finished(pack: Pack) {
        val older = packs.filter {
            it !== pack && it.at < pack.at && it.kind == pack.kind && (pack.kind == KIND_ROUTE || it.areaId == pack.areaId)
        }
        older.forEach { delete(it) }
    }

    private fun delete(pack: Pack) {
        packs.remove(pack)
        pack.region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        pack.region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = changed()
            override fun onError(error: String) = CarLog.add("Mapa bez internetu, mazanie: $error")
        })
        changed()
    }

    private fun reload(done: () -> Unit) {
        val m = manager ?: return
        m.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                packs.clear()
                for (region in offlineRegions.orEmpty()) {
                    val meta = try {
                        JSONObject(String(region.metadata))
                    } catch (e: Exception) {
                        continue
                    }
                    val pack = Pack(region, meta)
                    packs.add(pack)
                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            pack.status = status
                            changed()
                        }

                        override fun onError(error: String?) {}
                    })
                }
                // Stav príde asynchrónne; s rozhodnutiami počkáme, kým ho poznáme.
                Bg.main.postDelayed(done, 1500)
                changed()
            }

            override fun onError(error: String) = CarLog.add("Mapa bez internetu: $error")
        })
    }

    /** Zmena stavu: poslucháčom najviac 4× za sekundu. */
    private fun changed() {
        if (notifyPosted) return
        notifyPosted = true
        Bg.main.postDelayed({
            notifyPosted = false
            listeners.forEach { it.onOfflineMapsChanged() }
        }, 250)
    }

    /**
     * Vlastný klient HTTP pre MapLibre (rovnaké nastavenie ako predvolený): na adresu štýlu na stiahnutie
     * odpovie štýlom aplikácie, ostatné požiadavky idú na internet.
     */
    private fun installStyleServer() {
        val client = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 })
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url.host != STYLE_HOST) return@addInterceptor chain.proceed(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Cache-Control", "no-cache")
                    .body(MapStyle.json(dark = false).toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        HttpRequestUtil.setOkHttpClient(client)
    }

    private fun watchNetwork() {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        fun apply(caps: NetworkCapabilities?) {
            val nowOnline = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val nowUnmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
            if (nowOnline == online && nowUnmetered == unmetered) return
            online = nowOnline
            unmetered = nowUnmetered
            changed()
            if (online) checkUpdates()
        }
        apply(cm.getNetworkCapabilities(cm.activeNetwork))
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                Bg.main.post { apply(caps) }
            }

            override fun onLost(network: Network) {
                Bg.main.post { apply(null) }
            }
        })
    }

    private const val KIND_AREA = "area"
    private const val KIND_ROUTE = "route"

    private fun box(b: DoubleArray): List<Point> = listOf(
        Point.fromLngLat(b[1], b[0]), Point.fromLngLat(b[3], b[0]), Point.fromLngLat(b[3], b[2]),
        Point.fromLngLat(b[1], b[2]), Point.fromLngLat(b[1], b[0]),
    )

    private fun areaGeometry(area: Area): Geometry =
        if (area.boxes.size == 1) Polygon.fromLngLats(listOf(box(area.boxes[0])))
        else MultiPolygon.fromLngLats(area.boxes.map { listOf(box(it)) })

    /** Pás pozdĺž trasy: os trasy a dve rovnobežky po stranách (dlaždice, cez ktoré prechádzajú). */
    private fun routeGeometry(route: Route): Geometry {
        val points = Geo.thin(route.points, 150.0)
        fun line(side: Double) = LineString.fromLngLats(points.indices.map { i ->
            val a = points[max(0, i - 1)]
            val b = points[min(points.size - 1, i + 1)]
            val p = if (side == 0.0 || Geo.distance(a, b) < 1) points[i] else Geo.offset(points[i], Geo.bearing(a, b), side)
            Point.fromLngLat(p.lon, p.lat)
        })
        return MultiLineString.fromLineStrings(listOf(line(-ROUTE_SIDE_M), line(0.0), line(ROUTE_SIDE_M)))
    }

    /** Počet dlaždíc v obdĺžniku pre priblíženia [minZoom]..[maxZoom]. */
    private fun tileCount(b: DoubleArray, minZoom: Double, maxZoom: Double): Long {
        var total = 0L
        for (z in minZoom.toInt()..maxZoom.toInt()) {
            val n = 1 shl z
            fun x(lon: Double) = floor((lon + 180) / 360 * n).toLong()
            fun y(lat: Double): Long {
                val r = Math.toRadians(lat)
                return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * n).toLong()
            }
            total += (x(b[3]) - x(b[1]) + 1) * (y(b[0]) - y(b[2]) + 1)
        }
        return total
    }
}
