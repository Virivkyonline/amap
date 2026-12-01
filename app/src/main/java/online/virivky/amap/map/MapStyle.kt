package online.virivky.amap.map

import org.json.JSONArray
import org.json.JSONObject

/**
 * Vlastný štýl vektorovej mapy (dáta OpenStreetMap cez OpenFreeMap).
 * Nočné farby sú inšpirované tmavomodrým vzhľadom navigácie AMap.
 */
object MapStyle {
    private class Palette(
        val background: String,
        /** Farba podkladu pri veľkom priblížení (počas jazdy). */
        val backgroundNear: String,
        val residential: String,
        /** Zastavané územie pri jazde (v noci tyrkysové ako v AMap). */
        val residentialNear: String,
        val park: String,
        val wood: String,
        val water: String,
        val building: String,
        val path: String,
        val minor: String,
        val major: String,
        val motorway: String,
        /** Asfalt a okraje ciest pri veľkom priblížení. */
        val asphaltNear: String?,
        val edgeNear: String?,
        val casing: String?,
        val motorwayCasing: String?,
        val centerLine: String,
        val building3d: String,
        val rail: String,
        val boundary: String,
        val roadLabel: String,
        val placeLabel: String,
        val halo: String,
        val route: String,
        val routeCasing: String,
    )

    private val NIGHT = Palette(
        background = "#1b2232",
        backgroundNear = "#1c2233",
        residential = "#1e2637",
        residentialNear = "#283f42",
        park = "#1f3a3b",
        wood = "#1c3536",
        water = "#1d4a6e",
        building = "#262e42",
        path = "#2c3446",
        minor = "#3a4357",
        major = "#4a5469",
        motorway = "#5c6782",
        asphaltNear = "#212839",
        edgeNear = "#8e98b0",
        casing = null,
        motorwayCasing = null,
        centerLine = "#d8b93c",
        building3d = "#20262f",
        rail = "#333b4e",
        boundary = "#59627a",
        roadLabel = "#aeb6c7",
        placeLabel = "#dfe3ea",
        halo = "#1b2232",
        route = KAWASAKI,
        routeCasing = "#3a7a16",
    )

    // Deň ako navigácia AMap: svetlomodrý podklad, pri jazde tmavomodré cesty so svetlým okrajom.
    private val DAY = Palette(
        background = "#e6edf5",
        backgroundNear = "#d8e4f1",
        residential = "#e0e8f1",
        residentialNear = "#d0deed",
        park = "#cbe9d6",
        wood = "#bfe3cc",
        water = "#a9d5f3",
        building = "#d3deea",
        path = "#c3cfdd",
        minor = "#ffffff",
        major = "#ffffff",
        motorway = "#ffd77d",
        asphaltNear = "#18233a",
        edgeNear = "#f4f7fb",
        casing = null,
        motorwayCasing = null,
        centerLine = "#f2cf3d",
        building3d = "#cad6e4",
        rail = "#b9c4d2",
        boundary = "#8f99a8",
        roadLabel = "#3d4552",
        placeLabel = "#262a31",
        halo = "#ffffff",
        route = KAWASAKI,
        routeCasing = "#33700f",
    )

    private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""
    private const val NAME = """["coalesce",["get","name:sk"],["get","name:latin"],["get","name"]]"""
    private const val NOT_TUNNEL = """["!=",["get","brunnel"],"tunnel"]"""

    private fun width(vararg stops: Pair<Number, Number>) =
        """["interpolate",["exponential",1.5],["zoom"],${stops.joinToString(",") { "${it.first},${it.second}" }}]"""

    /** Hodnota výrazu [width] pri priblížení [z]. */
    private fun widthAt(stops: Array<Pair<Number, Number>>, z: Double): Double {
        val i = stops.indexOfLast { it.first.toDouble() <= z }.coerceIn(0, stops.size - 2)
        val z0 = stops[i].first.toDouble()
        val z1 = stops[i + 1].first.toDouble()
        val t = (Math.pow(1.5, z - z0) - 1) / (Math.pow(1.5, z1 - z0) - 1)
        val w0 = stops[i].second.toDouble()
        return w0 + (stops[i + 1].second.toDouble() - w0) * t.coerceIn(0.0, 1.0)
    }

    /** Šírka okraja cesty: šírka cesty + 1 až 3 px podľa priblíženia. */
    private fun casing(vararg stops: Pair<Number, Number>) =
        width(*stops.map { (z, w) -> z to w.toDouble() + (1.0 + (z.toDouble() - 14.0) * 2.0 / 3.0).coerceIn(1.0, 3.0) }.toTypedArray())

    /** Šírka či posun v metroch z vlastnosti [prop] prepočítaná na body obrazovky podľa priblíženia (~48,5° s. š.). */
    private fun meters(prop: String) =
        """["interpolate",["exponential",2],["zoom"],15,["*",["get","$prop"],0.632],22,["*",["get","$prop"],80.9]]"""

    /**
     * Ortofotomozaika SR (GKÚ Bratislava a Národné lesnícke centrum, zadarmo s uvedením zdroja) v dlaždiciach
     * Web Mercator zo servera Freemap Slovakia – rovnaký zdroj ponúka editorom OpenStreetMap. Mimo Slovenska
     * fotky nie sú a ostáva kreslená mapa.
     */
    private const val AERIAL_TILES = "https://ofmozaika.tiles.freemap.sk/{z}/{x}/{y}.jpg"
    const val AERIAL_CREDIT = "© GKÚ, NLC"

    /**
     * Výšky terénu pre tieňovanie (Terrain Tiles na AWS, verejné a bezplatné, kódovanie Terrarium):
     * mapa z nich sama vypočíta tiene svahov.
     */
    private const val RELIEF_TILES = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
    const val RELIEF_CREDIT = "Terrain Tiles (Mapzen, AWS)"

    /**
     * Vrstvy pre leteckú mapu: fotky nad kreslenými plochami (tie ostanú mimo Slovenska), 3D domy preč
     * (strechy sú na fotke), cesty pri priblížení postupne zmiznú, chodníky a trasa ostanú.
     */
    private fun aerialLayers(layers: List<String>, dark: Boolean): List<String> {
        val photo = """{"id":"aerial","type":"raster","source":"aerial","minzoom":8,
            "paint":{"raster-opacity":${linear(8 to 0, 9 to 1)},"raster-fade-duration":150""" +
            // V noci tlmene, aby fotka neoslňovala.
            (if (dark) ""","raster-brightness-max":0.55,"raster-saturation":-0.2""" else "") + "}}"
        val result = ArrayList<String>()
        for (layer in layers) {
            val o = JSONObject(layer)
            val id = o.getString("id")
            if (id == "building-3d") continue
            if (id == "route-tint" || id == "lanes-surface") {
                // Na fotke len jemne, nech cesta presvitá.
                if (id == "route-tint") o.getJSONObject("paint").put("line-opacity", JSONArray(linear(14.5 to 0, 15.5 to 0.5)))
                else o.getJSONObject("paint").put("fill-opacity", 0.6)
                result.add(o.toString())
                continue
            }
            if (o.optString("source-layer") == "transportation" && o.optString("type") == "line" &&
                id !in setOf("path", "rail", "ferry", "aerialway", "aerialway-ticks")
            ) {
                if (id.contains("center-line") || id.contains("lane-divider")) {
                    (o.optJSONObject("layout") ?: JSONObject().also { o.put("layout", it) }).put("visibility", "none")
                } else {
                    (o.optJSONObject("paint") ?: JSONObject().also { o.put("paint", it) })
                        .put("line-opacity", JSONArray(linear(12 to 0.9, 15 to 0.5, 16.5 to 0)))
                }
                result.add(o.toString())
            } else {
                result.add(layer)
            }
            if (id == "building") result.add(photo)
        }
        return result
    }

    /**
     * Čiarová vrstva trasy ešte raz pre zdroj „route-near“ (kúsok trasy od auta, prekresľovaný na každej snímke),
     * hneď za pôvodnou, aby boli všetky okraje trasy pod všetkými čiarami. Pre iné vrstvy null.
     */
    private fun nearCopy(layer: String): String? {
        if (!layer.contains(""""type":"line","source":"route"""")) return null
        return layer.replace(""""source":"route"""", """"source":"route-near"""")
            .replaceFirst(Regex(""""id":"([^"]+)""""), """"id":"$1-near"""")
    }

    private fun linear(vararg stops: Pair<Number, Number>) =
        """["interpolate",["linear"],["zoom"],${stops.joinToString(",") { "${it.first},${it.second}" }}]"""

    /** Farba ako text JSON: buď "#rrggbb", alebo výraz meniaci farbu podľa priblíženia. */
    private fun color(far: String, near: String?) =
        if (near == null) "\"$far\"" else """["interpolate",["linear"],["zoom"],14,"$far",16.2,"$near"]"""

    private fun road(id: String, classes: String, color: String, w: String, minzoom: Int) =
        """{"id":"$id","type":"line","source":"omt","source-layer":"transportation","minzoom":$minzoom,
           "filter":["all",["match",["get","class"],[$classes],true,false],$NOT_TUNNEL],
           "layout":{"line-cap":"round","line-join":"round"},
           "paint":{"line-color":$color,"line-width":$w}}"""

    /** Trasa v zelenej Kawasaki (Lime Green) – rovnaká ako farba auta „Kawasaki zelená“. */
    const val KAWASAKI = "#69be28"

    /** Podfarbenie nášho smeru jazdy pri jazde (tmavozelená k zelenej Kawasaki). */
    private const val TINT = "#1f4a2c"

    /** Neónová limetková – okraj trasy pri pulzovaní. */
    private const val GLOW = "#d4ff3a"

    /**
     * Farba okraja trasy podľa premávky; [glow] 0 až 1 = ako veľmi žiari (pulzovanie pri plynulej premávke,
     * okraje pri zápchach ostávajú).
     */
    fun routeCasingColor(dark: Boolean, glow: Double): String {
        val c = if (dark) NIGHT else DAY
        return trafficColor(mix(c.routeCasing, GLOW, glow.coerceIn(0.0, 1.0)), "#b89100", "#b3261e", "#6b0d14")
    }

    /** Farba medzi [a] a [b] (#rrggbb). */
    private fun mix(a: String, b: String, t: Double): String {
        fun channel(hex: String, i: Int) = hex.substring(1 + 2 * i, 3 + 2 * i).toInt(16)
        return "#" + (0..2).joinToString("") { i ->
            "%02x".format(Math.round(channel(a, i) + (channel(b, i) - channel(a, i)) * t).toInt())
        }
    }

    /** Farba trasy podľa premávky na úseku (vlastnosť „level“ z TomTom). */
    private fun trafficColor(free: String, slow: String, jam: String, stopped: String) =
        """["match",["coalesce",["get","level"],0],1,"$slow",2,"$jam",3,"$stopped","$free"]"""

    /**
     * [trafficKey] = kľúč TomTom; ak je zadaný, na cesty sa prekreslí živá premávka.
     * [aerial] = letecká mapa: fotky zhora namiesto kreslených plôch, cesty pri priblížení zmiznú (vidieť ich na fotke).
     * [relief] = tieňovanie terénu (kopce) zo Slovenska.
     * [tiles] = bez internetu adresy dlaždíc stiahnutej verzie mapy ([OfflineMaps]) namiesto popisu OpenFreeMap.
     */
    fun json(dark: Boolean, trafficKey: String? = null, aerial: Boolean = false, relief: Boolean = false, tiles: String? = null): String {
        val c = if (dark) NIGHT else DAY
        // Od priblíženia 17 majú cesty skutočnú šírku (diaľnica 11 m na smer, hlavná 10 m, vedľajšia 8 m,
        // miestna 6,5 m, obslužná 4 m) a s každým stupňom sa zdvojnásobujú – ako v AMap pri jazde.
        val motorwayStops = arrayOf<Pair<Number, Number>>(5 to 0.6, 10 to 2.2, 14 to 8, 16 to 15.4, 17 to 27.8, 18 to 55.6, 19 to 111, 20 to 222)
        val majorStops = arrayOf<Pair<Number, Number>>(8 to 0.5, 12 to 2.2, 15 to 9, 16 to 13, 17 to 25.3, 18 to 50.6, 19 to 101, 20 to 202)
        val secondaryStops = arrayOf<Pair<Number, Number>>(10 to 0.5, 13 to 2.4, 15 to 7, 16 to 10.6, 17 to 20.2, 18 to 40.4, 19 to 81, 20 to 162)
        val minorStops = arrayOf<Pair<Number, Number>>(13 to 0.6, 15 to 4.5, 16 to 8.2, 17 to 16.4, 18 to 32.9, 19 to 65.7, 20 to 131)
        val serviceStops = arrayOf<Pair<Number, Number>>(14 to 0.5, 16 to 3.5, 17 to 10.1, 18 to 20.2, 19 to 40.4, 20 to 81)
        val serviceW = width(*serviceStops)
        // Priechod pre chodcov: 6 pruhov pozdĺž cesty na ~90 % jej šírky podľa triedy cesty, aby nepresahoval cez okraj.
        // [perBar] = násobí sa vlastnosťou „f“ (poloha pruhu od stredu cesty ako podiel šírky priechodu).
        fun byRoad(scale: Double, perBar: Boolean) = """["interpolate",["exponential",1.5],["zoom"],""" +
            listOf(15, 16, 17, 18, 19, 20).joinToString(",") { z ->
                fun w(stops: Array<Pair<Number, Number>>) = Math.round(widthAt(stops, z.toDouble()) * scale * 1000) / 1000.0
                val match = """["match",["get","c"],"major",${w(majorStops)},"secondary",${w(secondaryStops)},""" +
                    """"service",${w(serviceStops)},${w(minorStops)}]"""
                "$z," + if (perBar) """["*",["get","f"],$match]""" else match
            } + "]"
        val zebraColor = "#f4f6f8"

        // V noci: pri jazde tmavý asfalt so svetlými okrajmi, pri oddialení modrosivé cesty.
        val near = c.asphaltNear
        val edge = c.edgeNear
        val minorColor = color(c.minor, near)
        val majorColor = color(c.major, near)
        val motorwayColor = color(c.motorway, near)

        val roads = buildList {
            add(
                """{"id":"path","type":"line","source":"omt","source-layer":"transportation","minzoom":15,
                "filter":["match",["get","class"],["path","pedestrian","track"],true,false],
                "paint":{"line-color":"${c.path}","line-width":${width(15 to 1, 18 to 3)},"line-dasharray":[2,1.5]}}"""
            )
            // Tunely (aj podjazdy): polopriehľadná svetlejšia cesta s tenkými prerušovanými okrajmi pod ostatnými
            // cestami, ako v AMap – inak by trasa v tuneli išla „mimo cesty“. [scale] = podiel šírky cesty.
            fun tunnelWidth(scale: Double) = """["interpolate",["exponential",1.5],["zoom"],""" +
                listOf(12, 14, 15, 16, 17, 18, 19, 20).joinToString(",") { z ->
                    fun w(stops: Array<Pair<Number, Number>>) = Math.round(widthAt(stops, z.toDouble()) * scale * 100) / 100.0
                    """$z,["match",["get","class"],"motorway",${w(motorwayStops)},["trunk","primary"],${w(majorStops)},""" +
                        """["secondary","tertiary"],${w(secondaryStops)},"service",${w(serviceStops)},${w(minorStops)}]"""
                } + "]"
            val tunnelFilter = """["all",["==",["get","brunnel"],"tunnel"],""" +
                """["match",["get","class"],["motorway","trunk","primary","secondary","tertiary","minor","service"],true,false]]"""
            add(
                """{"id":"tunnel","type":"line","source":"omt","source-layer":"transportation","minzoom":12,
                "filter":$tunnelFilter,
                "layout":{"line-join":"round"},
                "paint":{"line-color":"${if (dark) "#5d6880" else "#97a2b6"}","line-opacity":0.5,"line-width":${tunnelWidth(1.0)}}}"""
            )
            for ((id, side) in listOf("tunnel-edge-left" to -0.5, "tunnel-edge-right" to 0.5)) {
                add(
                    """{"id":"$id","type":"line","source":"omt","source-layer":"transportation","minzoom":14,
                    "filter":$tunnelFilter,
                    "paint":{"line-color":"${if (dark) "#c3cbe0" else "#5e6a80"}","line-opacity":0.85,"line-dasharray":[3,2.5],
                      "line-width":${linear(14 to 0.8, 17 to 1.4, 20 to 3)},"line-offset":${tunnelWidth(side)}}}"""
                )
            }
            val casingColor = c.casing?.let { "\"$it\"" } ?: edge?.let { color(c.minor, it) }
            val motorwayCasing = c.motorwayCasing?.let { "\"$it\"" } ?: edge?.let { color(c.motorway, it) }
            if (casingColor != null) {
                add(road("minor-casing", "\"minor\",\"service\"", casingColor, casing(*minorStops), 13))
                add(road("secondary-casing", "\"secondary\",\"tertiary\"", casingColor, casing(*secondaryStops), 10))
                add(road("major-casing", "\"primary\",\"trunk\"", casingColor, casing(*majorStops), 8))
            }
            if (motorwayCasing != null) {
                add(road("motorway-casing", "\"motorway\"", motorwayCasing, casing(*motorwayStops), 5))
            }
            add(road("service", "\"service\"", minorColor, serviceW, 14))
            add(road("minor", "\"minor\"", minorColor, width(*minorStops), 13))
            add(road("secondary", "\"secondary\",\"tertiary\"", majorColor, width(*secondaryStops), 10))
            add(road("major", "\"primary\",\"trunk\"", majorColor, width(*majorStops), 8))
            add(road("motorway", "\"motorway\"", motorwayColor, width(*motorwayStops), 5))
            // Mosty: tieň pod mostom a svetlý okraj, nad ostatnými cestami (cesta po moste ide hore).
            fun bridge(id: String, classes: String, roadColor: String, stops: Array<Pair<Number, Number>>) {
                val filter = """["all",["==",["get","brunnel"],"bridge"],["match",["get","class"],[$classes],true,false]]"""
                add(
                    """{"id":"bridge-$id-shadow","type":"line","source":"omt","source-layer":"transportation","minzoom":14,
                    "filter":$filter,"layout":{"line-join":"round"},
                    "paint":{"line-color":"#000000","line-opacity":${if (dark) 0.45 else 0.25},"line-width":${casing(*stops)},
                      "line-translate":[1.5,3.5],"line-translate-anchor":"viewport"}}"""
                )
                add(
                    """{"id":"bridge-$id-casing","type":"line","source":"omt","source-layer":"transportation","minzoom":14,
                    "filter":$filter,"layout":{"line-join":"round"},
                    "paint":{"line-color":"${edge ?: c.boundary}","line-width":${casing(*stops)}}}"""
                )
                add(
                    """{"id":"bridge-$id","type":"line","source":"omt","source-layer":"transportation","minzoom":14,
                    "filter":$filter,"layout":{"line-join":"round"},
                    "paint":{"line-color":$roadColor,"line-width":${width(*stops)}}}"""
                )
            }
            bridge("minor", "\"minor\",\"service\"", minorColor, minorStops)
            bridge("secondary", "\"secondary\",\"tertiary\"", majorColor, secondaryStops)
            bridge("major", "\"primary\",\"trunk\"", majorColor, majorStops)
            bridge("motorway", "\"motorway\"", motorwayColor, motorwayStops)
            // Žltá prerušovaná stredová čiara na obojsmerných cestách.
            add(
                """{"id":"center-line","type":"line","source":"omt","source-layer":"transportation","minzoom":16,
                "filter":["all",["match",["get","class"],["primary","secondary","tertiary","minor"],true,false],
                  ["!=",["get","oneway"],1],$NOT_TUNNEL],
                "paint":{"line-color":"${c.centerLine}","line-width":${linear(16 to 1, 18 to 2.5, 20 to 6)},"line-dasharray":[5,4]}}"""
            )
            // Biele prerušované čiary medzi jazdnými pruhmi na diaľniciach a rýchlostných cestách.
            add(
                """{"id":"lane-divider","type":"line","source":"omt","source-layer":"transportation","minzoom":15,
                "filter":["all",["!=",["get","ramp"],1],$NOT_TUNNEL,
                  ["any",["==",["get","class"],"motorway"],["all",["==",["get","class"],"trunk"],["==",["get","oneway"],1]]]],
                "paint":{"line-color":"#e6e9ef","line-opacity":0.8,
                  "line-width":${linear(15 to 0.8, 18 to 2.5, 20 to 6)},"line-dasharray":[6,6]}}"""
            )
            add(
                """{"id":"rail","type":"line","source":"omt","source-layer":"transportation","minzoom":12,
                "filter":["match",["get","class"],["rail","transit"],true,false],
                "paint":{"line-color":"${c.rail}","line-width":${width(12 to 1, 18 to 3)},"line-dasharray":[3,2]}}"""
            )
            // Trajekty a lanovky či vleky (krátke priečky ako na turistických mapách).
            add(
                """{"id":"ferry","type":"line","source":"omt","source-layer":"transportation","minzoom":8,
                "filter":["==",["get","class"],"ferry"],
                "paint":{"line-color":"${if (dark) "#5b9be6" else "#3d7fd0"}","line-width":${linear(8 to 1, 14 to 2, 18 to 3)},"line-dasharray":[3,2]}}"""
            )
            val aerialway = """["any",["==",["get","class"],"aerialway"],["match",["get","subclass"],""" +
                """["cable_car","gondola","chair_lift","drag_lift","t-bar","j-bar","platter","rope_tow","mixed_lift","zip_line","goods"],true,false]]"""
            val aerialwayColor = if (dark) "#b9bfcc" else "#4a505c"
            add(
                """{"id":"aerialway","type":"line","source":"omt","source-layer":"transportation","minzoom":12,
                "filter":$aerialway,
                "paint":{"line-color":"$aerialwayColor","line-width":${linear(12 to 1, 16 to 1.6, 18 to 2.2)}}}"""
            )
            add(
                """{"id":"aerialway-ticks","type":"line","source":"omt","source-layer":"transportation","minzoom":14,
                "filter":$aerialway,
                "paint":{"line-color":"$aerialwayColor","line-width":${linear(14 to 5, 18 to 8)},"line-dasharray":[0.2,7]}}"""
            )
        }

        val layers = buildList {
            add("""{"id":"background","type":"background","paint":{"background-color":${color(c.background, c.backgroundNear)}}}""")
            add(
                """{"id":"residential","type":"fill","source":"omt","source-layer":"landuse","minzoom":9,
                "filter":["match",["get","class"],["residential","suburb","neighbourhood","commercial","retail","industrial"],true,false],
                "paint":{"fill-color":${color(c.residential, c.residentialNear)}}}"""
            )
            // Plochy podľa využitia: cintoríny, nemocnice, školy, športoviská, armáda, lomy, železnice.
            listOf(
                arrayOf("cemetery", "\"cemetery\"", "#d3e2cf", "#223229"),
                arrayOf("hospital", "\"hospital\"", "#f5dfe2", "#382a31"),
                arrayOf("school", "\"school\",\"university\",\"college\",\"kindergarten\"", "#f2ead0", "#33311f"),
                arrayOf("sport", "\"stadium\",\"pitch\",\"playground\",\"track\"", "#cde9d2", "#1d3a2a"),
                arrayOf("military", "\"military\"", "#f1d9d6", "#3a2727"),
                arrayOf("quarry", "\"quarry\"", "#dcd6cc", "#2f2c28"),
                arrayOf("railway", "\"railway\",\"garages\"", "#e0e2e8", "#262a33"),
            ).forEach { (id, classes, day, night) ->
                add(
                    """{"id":"landuse-$id","type":"fill","source":"omt","source-layer":"landuse","minzoom":12,
                    "filter":["match",["get","class"],[$classes],true,false],
                    "paint":{"fill-color":"${if (dark) night else day}","fill-opacity":${linear(12 to 0, 13 to 1)}}}"""
                )
            }
            add(
                """{"id":"wood","type":"fill","source":"omt","source-layer":"landcover",
                "filter":["match",["get","class"],["wood","forest"],true,false],
                "paint":{"fill-color":"${c.wood}"}}"""
            )
            add(
                """{"id":"grass","type":"fill","source":"omt","source-layer":"landcover",
                "filter":["match",["get","class"],["grass","farmland","wetland"],true,false],
                "paint":{"fill-color":"${c.park}","fill-opacity":0.7}}"""
            )
            // Kosodrevina a vresoviská, skaly, piesok, ľad.
            listOf(
                arrayOf("scrub", "subclass", "\"scrub\",\"heath\"", "#b5d6a2", "#22382b"),
                arrayOf("rock", "class", "\"rock\"", "#dcd9d3", "#2d2e33"),
                arrayOf("sand", "class", "\"sand\"", "#eee2bf", "#3a3527"),
                arrayOf("ice", "class", "\"ice\"", "#eef6fa", "#2b3542"),
            ).forEach { (id, key, classes, day, night) ->
                add(
                    """{"id":"landcover-$id","type":"fill","source":"omt","source-layer":"landcover",
                    "filter":["match",["get","$key"],[$classes],true,false],
                    "paint":{"fill-color":"${if (dark) night else day}"}}"""
                )
            }
            add("""{"id":"park","type":"fill","source":"omt","source-layer":"park","paint":{"fill-color":"${c.park}"}}""")
            add("""{"id":"water","type":"fill","source":"omt","source-layer":"water","paint":{"fill-color":"${c.water}"}}""")
            add(
                """{"id":"waterway","type":"line","source":"omt","source-layer":"waterway","minzoom":10,
                "paint":{"line-color":"${c.water}","line-width":${width(10 to 1, 18 to 6)}}}"""
            )
            // Tieňovanie terénu (reliéf) z výškových dát – tieň len na svahoch, rovina ostane bez zmeny farby;
            // pri jazde v meste slabšie.
            if (relief && !aerial) {
                add(
                    """{"id":"relief","type":"hillshade","source":"relief","minzoom":8,
                    "paint":{"hillshade-exaggeration":${linear(8 to 0.0, 9.5 to 0.55, 13 to 0.5, 15 to 0.35, 17 to 0.15)},
                      "hillshade-illumination-direction":315,
                      "hillshade-shadow-color":"${if (dark) "rgba(0,0,0,0.55)" else "rgba(38,58,48,0.42)"}",
                      "hillshade-highlight-color":"${if (dark) "rgba(150,170,190,0.10)" else "rgba(255,255,255,0.35)"}",
                      "hillshade-accent-color":"${if (dark) "rgba(0,0,0,0.25)" else "rgba(60,80,70,0.25)"}"}}"""
                )
            }
            // Letiská: vzletové a rolovacie dráhy.
            val runway = if (dark) "#3a4254" else "#cfd4dd"
            add(
                """{"id":"aeroway-area","type":"fill","source":"omt","source-layer":"aeroway","minzoom":11,
                "filter":["all",["==",["geometry-type"],"Polygon"],["match",["get","class"],["runway","taxiway","apron"],true,false]],
                "paint":{"fill-color":"$runway"}}"""
            )
            add(
                """{"id":"aeroway-line","type":"line","source":"omt","source-layer":"aeroway","minzoom":11,
                "filter":["all",["==",["geometry-type"],"LineString"],["match",["get","class"],["runway","taxiway"],true,false]],
                "paint":{"line-color":"$runway",
                  "line-width":["interpolate",["exponential",1.5],["zoom"],11,["match",["get","class"],"runway",3,1],17,["match",["get","class"],"runway",45,15]]}}"""
            )
            add(
                """{"id":"building","type":"fill","source":"omt","source-layer":"building","minzoom":14,"maxzoom":15.5,
                "paint":{"fill-color":"${c.building}","fill-opacity":${linear(14 to 0, 15 to 1)}}}"""
            )
            addAll(roads)
            if (trafficKey != null) {
                add(
                    """{"id":"traffic","type":"raster","source":"traffic","minzoom":8,
                    "paint":{"raster-opacity":${linear(8 to 0.75, 14 to 0.9)}}}"""
                )
            }
            // Šípky v smere jazdy na jednosmerných uliciach.
            add(
                """{"id":"oneway","type":"symbol","source":"omt","source-layer":"transportation","minzoom":16,
                "filter":["all",["match",["get","oneway"],[1,-1],true,false],
                  ["match",["get","class"],["primary","secondary","tertiary","minor","service"],true,false],$NOT_TUNNEL],
                "layout":{"symbol-placement":"line","symbol-spacing":${linear(16 to 90, 19 to 170)},"icon-image":"oneway",
                  "icon-rotate":["match",["get","oneway"],-1,180,0],"icon-rotation-alignment":"map",
                  "icon-allow-overlap":true,"icon-ignore-placement":true,"icon-size":${linear(16 to 0.6, 18 to 0.9, 20 to 1.3)}},
                "paint":{"icon-opacity":0.75}}"""
            )
            add(
                """{"id":"boundary","type":"line","source":"omt","source-layer":"boundary",
                "filter":["all",["<=",["get","admin_level"],2],["!=",["get","maritime"],1]],
                "paint":{"line-color":"${c.boundary}","line-width":${width(3 to 0.6, 10 to 1.5)},"line-dasharray":[4,2]}}"""
            )
            // 3D budovy pri jazde.
            add(
                """{"id":"building-3d","type":"fill-extrusion","source":"omt","source-layer":"building","minzoom":15.5,
                "paint":{"fill-extrusion-color":"${c.building3d}","fill-extrusion-opacity":0.9,
                  "fill-extrusion-height":["coalesce",["get","render_height"],8],
                  "fill-extrusion-base":["coalesce",["get","render_min_height"],0]}}"""
            )

            // Iné varianty trasy v náhľade (sivé, ťuknutím sa vyberú).
            add(
                """{"id":"alt-casing","type":"line","source":"alternatives",
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"${if (dark) "#4b5567" else "#8f9aab"}",
                  "line-width":${linear(5 to 4, 12 to 8, 15 to 12, 17 to 17, 18 to 23)}}}"""
            )
            add(
                """{"id":"alt-line","type":"line","source":"alternatives",
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"${if (dark) "#8792a6" else "#c5cdd8"}",
                  "line-width":${linear(5 to 2.5, 12 to 5, 15 to 8.5, 17 to 13, 18 to 18)}}}"""
            )

            // Cesta, po ktorej vedie trasa, zvýraznená tyrkysovou (ako v AMap) – najviac na šírku cesty.
            add(
                """{"id":"route-tint","type":"line","source":"route-tint","minzoom":14.5,
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"$TINT","line-opacity":${linear(14.5 to 0, 15.5 to 1)},
                  "line-width":["interpolate",["exponential",2],["zoom"],14.5,["*",["get","w"],0.45],22,["*",["get","w"],80.9]]}}"""
            )
            add(
                """{"id":"route-corridor","type":"line","source":"route","minzoom":12,"maxzoom":15.5,
                "filter":["!=",["get","foot"],1],
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"#2c5a22","line-opacity":0.8,
                  "line-width":${width(12 to 2, 13 to 2.5, 15 to 4.2, 16 to 7.5, 17 to 15, 18 to 30, 19 to 60, 20 to 121)}}}"""
            )

            // Trasa so svetlým žiarom pri aute a bielymi šípkami v smere jazdy.
            add(
                """{"id":"route-casing","type":"line","source":"route",
                "filter":["!=",["get","foot"],1],
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":${routeCasingColor(dark, 0.0)},
                  "line-width":${linear(5 to 4, 12 to 6.5, 15 to 7, 16 to 8.5, 17 to 12.5, 18 to 22, 19 to 44, 20 to 88)}}}"""
            )
            add(
                """{"id":"route-line","type":"line","source":"route",
                "filter":["!=",["get","foot"],1],
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":${trafficColor(c.route, "#f5c518", "#f2453d", "#9b1622")},
                  "line-width":${linear(5 to 2.5, 12 to 4.5, 15 to 5, 16 to 6, 17 to 9, 18 to 16.5, 19 to 33, 20 to 66)}}}"""
            )
            // Svetlé pruhy, ktoré plynú po trase v smere jazdy (mapa ich posúva, pozri NavMap).
            add(
                """{"id":"route-flow","type":"line","source":"route",
                "filter":["!=",["get","foot"],1],
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"#f6ffe4","line-opacity":0.6,"line-dasharray":[0,4,3],
                  "line-width":${linear(5 to 1.2, 12 to 2.2, 15 to 2.5, 16 to 3, 17 to 4.5, 18 to 8.2, 19 to 16.5, 20 to 33)}}}"""
            )
            // Pri veľkom priblížení tmavá medzera medzi pruhmi trasy a čiary cesty nad trasou (ako v AMap).
            add(
                """{"id":"route-gap","type":"line","source":"route","minzoom":17,
                "filter":["!=",["get","foot"],1],
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"${if (dark) "#2f6512" else "#3f8318"}","line-opacity":0.85,
                  "line-width":["interpolate",["exponential",2],["zoom"],17,1.3,22,42]}}"""
            )
            // Pruhy pred manévrom (pohľad na pruhy): nad trasou, ale pod čiarami cesty a priechodmi pre chodcov,
            // ktoré idú cez celú cestu. Posuny do strany sú už v tvare čiar (NavMap), preto bez line-offset.
            add(
                """{"id":"lanes-surface","type":"fill","source":"lanes","minzoom":15,"filter":["==",["get","k"],"surface"],
                "paint":{"fill-color":"$TINT"}}"""
            )
            add(
                """{"id":"lanes-good","type":"fill","source":"lanes","minzoom":15,"filter":["==",["get","k"],"good"],
                "paint":{"fill-color":"${c.route}","fill-opacity":0.95}}"""
            )
            add(
                """{"id":"lanes-sep","type":"line","source":"lanes","minzoom":15,"filter":["==",["get","k"],"sep"],
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"#FFFFFF","line-opacity":0.9,"line-dasharray":[14,20],
                  "line-width":${meters("w")}}}"""
            )
            add(
                """{"id":"lanes-edge","type":"line","source":"lanes","minzoom":15,"filter":["==",["get","k"],"edge"],
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"${c.edgeNear ?: "#6E7586"}","line-width":${meters("w")}}}"""
            )
            // Svetelná vlna, ktorá beží po trase od auta dopredu (farebný prechod posúva NavMap).
            add(
                """{"id":"route-pulse","type":"line","source":"route-pulse",
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-width":${linear(12 to 5, 15 to 6, 16 to 7, 17 to 10, 18 to 18, 19 to 36, 20 to 72)},
                  "line-gradient":["interpolate",["linear"],["line-progress"],0,"rgba(255,255,255,0)",1,"rgba(255,255,255,0)"]}}"""
            )
            add(
                """{"id":"route-center-line","type":"line","source":"omt","source-layer":"transportation","minzoom":16,
                "filter":["all",["match",["get","class"],["primary","secondary","tertiary","minor"],true,false],
                  ["!=",["get","oneway"],1],$NOT_TUNNEL],
                "paint":{"line-color":"${c.centerLine}","line-width":${linear(16 to 1, 18 to 2.5, 20 to 6)},"line-dasharray":[5,4]}}"""
            )
            add(
                """{"id":"route-lane-divider","type":"line","source":"omt","source-layer":"transportation","minzoom":16,
                "filter":["all",["!=",["get","ramp"],1],$NOT_TUNNEL,
                  ["any",["==",["get","class"],"motorway"],["all",["==",["get","class"],"trunk"],["==",["get","oneway"],1]]]],
                "paint":{"line-color":"#e6e9ef","line-opacity":0.8,
                  "line-width":${linear(16 to 1, 18 to 2.5, 20 to 6)},"line-dasharray":[6,6]}}"""
            )
            // Priechody pre chodcov nad trasou (trasa ich neprekrýva, ako v AMap): každý pruh je krátka čiara
            // pozdĺž cesty posunutá od jej stredu, šírky podľa cesty – ani v 3D nepresahujú cez okraj cesty.
            add(
                """{"id":"crossings","type":"line","source":"crossings","minzoom":15,
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"$zebraColor","line-opacity":0.95,
                  "line-width":${byRoad(0.94 / 6 * 0.6, false)},"line-offset":${byRoad(0.94, true)}}}"""
            )
            // Pešia trasa: modré bodky s bielym okrajom (ako pešie trasy v iných navigáciách).
            add(
                """{"id":"route-walk-casing","type":"line","source":"route","filter":["==",["get","foot"],1],
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"#ffffff","line-dasharray":[0,1.48],
                  "line-width":${linear(12 to 6.75, 16 to 10, 18 to 13.5, 20 to 18.9)}}}"""
            )
            add(
                """{"id":"route-walk","type":"line","source":"route","filter":["==",["get","foot"],1],
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-color":"#2f6fe0","line-dasharray":[0,2],
                  "line-width":${linear(12 to 5, 16 to 7.4, 18 to 10, 20 to 14)}}}"""
            )
            add(
                """{"id":"route-glow","type":"line","source":"route-head",
                "layout":{"line-cap":"round","line-join":"round"},
                "paint":{"line-width":${linear(12 to 4, 15 to 5, 16 to 6, 17 to 9, 18 to 16.5, 19 to 33, 20 to 66)},
                  "line-gradient":["interpolate",["linear"],["line-progress"],0,"rgba(255,255,240,0.95)",0.6,"rgba(212,255,58,0.45)",1,"rgba(105,190,40,0)"]}}"""
            )
            add(
                """{"id":"route-chevrons","type":"symbol","source":"route","minzoom":13,
                "filter":["!=",["get","foot"],1],
                "layout":{"symbol-placement":"line","symbol-spacing":${linear(13 to 60, 18 to 120)},
                  "icon-image":"chevron","icon-size":${linear(13 to 0.55, 15 to 0.75, 18 to 1.2)},
                  "icon-allow-overlap":true,"icon-ignore-placement":true,"icon-rotation-alignment":"map",
                  "icon-keep-upright":false},
                "paint":{"icon-opacity":0.85}}"""
            )

            add(
                """{"id":"lane-marks","type":"symbol","source":"lane-marks","minzoom":15,
                "layout":{"icon-image":["get","icon"],"icon-rotate":["get","bearing"],"icon-rotation-alignment":"map",
                  "icon-pitch-alignment":"map","icon-allow-overlap":true,"icon-ignore-placement":true,
                  "icon-size":["interpolate",["exponential",2],["zoom"],15,["*",0.092,["get","s"]],22,["*",11.7,["get","s"]]]}}"""
            )

            // Čísla domov pri veľkom priblížení.
            add(
                """{"id":"housenumber","type":"symbol","source":"omt","source-layer":"housenumber","minzoom":17,
                "layout":{"text-field":["get","housenumber"],"text-font":["Noto Sans Regular"],"text-size":${linear(17 to 10, 19 to 12)}},
                "paint":{"text-color":"${if (dark) "#8f98aa" else "#6b7380"}","text-halo-color":"${c.halo}","text-halo-width":1}}"""
            )
            // Body záujmu priamo v mape: pumpy, nabíjačky, parkoviská, jedlo, obchody, ubytovanie, lekárne,
            // bankomaty, nemocnice a stanice – malé okrúhle ikony s názvom.
            add(
                """{"id":"poi-base","type":"symbol","source":"omt","source-layer":"poi","minzoom":15,
                "filter":["all",["!=",["get","class"],"fuel"],["!=",["get","subclass"],"charging_station"],["any",
                  ["match",["get","class"],["parking","restaurant","fast_food","cafe","grocery","lodging","pharmacy","bank","hospital",
                    "police","toilets","campsite","drinking_water"],true,false],
                  ["match",["get","subclass"],["supermarket","convenience","atm","station","halt","post_office","viewpoint","spring",
                    "drinking_water","camp_site","shelter"],true,false]]],
                "layout":{"icon-image":["case",
                    ["==",["get","subclass"],"charging_station"],"b-ev",
                    ["match",["get","subclass"],["station","halt"],true,false],"b-train",
                    ["==",["get","subclass"],"atm"],"b-atm",
                    ["match",["get","subclass"],["supermarket","convenience"],true,false],"b-shop",
                    ["==",["get","subclass"],"post_office"],"b-post",
                    ["==",["get","subclass"],"viewpoint"],"b-view",
                    ["match",["get","subclass"],["spring","drinking_water"],true,false],"b-water",
                    ["match",["get","subclass"],["camp_site","shelter"],true,false],"b-camp",
                    ["match",["get","class"],
                      "fuel","b-fuel","parking","b-parking","restaurant","b-food","fast_food","b-food","cafe","b-cafe",
                      "grocery","b-shop","lodging","b-hotel","pharmacy","b-pharmacy","bank","b-atm","hospital","b-hospital",
                      "police","b-police","toilets","b-wc","campsite","b-camp","drinking_water","b-water",""]],
                  "icon-size":${linear(15 to 0.8, 18 to 1.0)},"symbol-sort-key":["coalesce",["get","rank"],99],
                  "text-field":$NAME,"text-font":["Noto Sans Regular"],"text-size":11,"text-offset":[0,1.2],
                  "text-anchor":"top","text-optional":true,"text-max-width":8},
                "paint":{"text-color":"${if (dark) "#c3cad6" else "#4a5160"}","text-halo-color":"${c.halo}","text-halo-width":1.3}}"""
            )
            // Zastávky autobusov a električiek až pri veľkom priblížení (je ich veľa).
            add(
                """{"id":"poi-transit","type":"symbol","source":"omt","source-layer":"poi","minzoom":16,
                "filter":["any",["==",["get","class"],"bus"],["match",["get","subclass"],["bus_stop","tram_stop"],true,false]],
                "layout":{"icon-image":["case",["==",["get","subclass"],"tram_stop"],"b-tram","b-bus"],
                  "icon-size":${linear(16 to 0.8, 18 to 1.0)},"symbol-sort-key":["coalesce",["get","rank"],99],
                  "text-field":$NAME,"text-font":["Noto Sans Regular"],"text-size":10,"text-offset":[0,1.1],
                  "text-anchor":"top","text-optional":true,"text-max-width":8},
                "paint":{"text-color":"${if (dark) "#aab3c2" else "#5a6170"}","text-halo-color":"${c.halo}","text-halo-width":1.2}}"""
            )
            // Vrcholy s výškou a letiská.
            add(
                """{"id":"peak","type":"symbol","source":"omt","source-layer":"mountain_peak","minzoom":11,
                "filter":["match",["get","class"],["peak","volcano"],true,false],
                "layout":{"icon-image":"peak","icon-size":0.9,"symbol-sort-key":["coalesce",["get","rank"],99],
                  "text-field":["case",["has","ele"],["concat",$NAME,"\n",["to-string",["get","ele"]]," m"],$NAME],
                  "text-font":["Noto Sans Regular"],"text-size":11,"text-offset":[0,0.8],"text-anchor":"top","text-optional":true},
                "paint":{"text-color":"${if (dark) "#d2c3a4" else "#6b4f2a"}","text-halo-color":"${c.halo}","text-halo-width":1.3}}"""
            )
            add(
                """{"id":"airport","type":"symbol","source":"omt","source-layer":"aerodrome_label","minzoom":9,
                "layout":{"icon-image":"airport","text-field":$NAME,"text-font":["Noto Sans Regular"],"text-size":11,
                  "text-offset":[0,1.1],"text-anchor":"top","text-optional":true},
                "paint":{"text-color":"${if (dark) "#c3cad6" else "#4a5160"}","text-halo-color":"${c.halo}","text-halo-width":1.3}}"""
            )
            // Popisy ciest a miest.
            add(
                """{"id":"road-label","type":"symbol","source":"omt","source-layer":"transportation_name","minzoom":13,
                "filter":["match",["get","class"],["motorway","trunk","primary","secondary","tertiary","minor","service"],true,false],
                "layout":{"symbol-placement":"line","text-field":$NAME,"text-font":["Noto Sans Regular"],
                  "text-size":${linear(13 to 11, 16 to 14, 18 to 17)},"text-letter-spacing":0.04,"text-max-angle":30},
                "paint":{"text-color":${color(c.roadLabel, if (dark) null else "#eef2f8")},"text-halo-color":${color(c.halo, c.asphaltNear)},"text-halo-width":1.6}}"""
            )
            add(
                """{"id":"water-label","type":"symbol","source":"omt","source-layer":"water_name","minzoom":11,
                "layout":{"text-field":$NAME,"text-font":["Noto Sans Italic"],"text-size":12},
                "paint":{"text-color":"${c.roadLabel}","text-halo-color":"${c.halo}","text-halo-width":1.2}}"""
            )
            add(
                """{"id":"place-small","type":"symbol","source":"omt","source-layer":"place","minzoom":11,
                "filter":["match",["get","class"],["village","suburb","hamlet","neighbourhood","quarter"],true,false],
                "layout":{"text-field":$NAME,"text-font":["Noto Sans Regular"],"text-size":${linear(11 to 11, 15 to 15)}},
                "paint":{"text-color":"${c.placeLabel}","text-halo-color":"${c.halo}","text-halo-width":1.5}}"""
            )
            add(
                """{"id":"place-big","type":"symbol","source":"omt","source-layer":"place","minzoom":4,
                "filter":["match",["get","class"],["city","town"],true,false],
                "layout":{"text-field":$NAME,"text-font":["Noto Sans Bold"],"text-size":${linear(5 to 11, 10 to 15, 14 to 19)}},
                "paint":{"text-color":"${c.placeLabel}","text-halo-color":"${c.halo}","text-halo-width":1.6}}"""
            )

            // Pumpy a nabíjačky vždy (aj keď sa prekrývajú s názvom cesty) – pri jazde sú najdôležitejšie.
            add(
                """{"id":"poi-fuel","type":"symbol","source":"omt","source-layer":"poi","minzoom":13,
                "filter":["any",["==",["get","class"],"fuel"],["==",["get","subclass"],"charging_station"]],
                "layout":{"icon-image":["case",["==",["get","subclass"],"charging_station"],"b-ev","b-fuel"],
                  "icon-size":${linear(13 to 0.75, 18 to 1.0)},"icon-allow-overlap":true,
                  "text-field":["step",["zoom"],"",15,["coalesce",["get","name"],["get","brand"],""]],"text-font":["Noto Sans Regular"],"text-size":11,
                  "text-offset":[0,1.2],"text-anchor":"top","text-optional":true,"text-max-width":8},
                "paint":{"text-color":"${if (dark) "#c3cad6" else "#4a5160"}","text-halo-color":"${c.halo}","text-halo-width":1.3}}"""
            )

            // Šípka manévru (biela s modrým okrajom) nad popismi.
            add(
                """{"id":"arrow-casing","type":"line","source":"arrow",
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"#1f6fff","line-width":${linear(14 to 9, 16 to 11, 17 to 13, 18 to 18, 19 to 33, 20 to 64)}}}"""
            )
            add(
                """{"id":"arrow-line","type":"line","source":"arrow",
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":"#ffffff","line-width":${linear(14 to 5.5, 16 to 7, 17 to 9, 18 to 13, 19 to 25, 20 to 48)}}}"""
            )
            add(
                """{"id":"arrow-head","type":"symbol","source":"arrowhead",
                "layout":{"icon-image":"arrowhead","icon-rotate":["get","bearing"],"icon-rotation-alignment":"map",
                  "icon-pitch-alignment":"map","icon-size":${linear(14 to 0.32, 16 to 0.42, 17 to 0.52, 18 to 0.74, 19 to 1.4, 20 to 2.7)},
                  "icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )

            // Uzávierky a práce na ceste ako prerušovaná čiara, udalosti ako dopravné značky.
            add(
                """{"id":"incident-lines","type":"line","source":"incident-lines","minzoom":10,
                "layout":{"line-cap":"butt","line-join":"round"},
                "paint":{"line-color":["case",["==",["get","closed"],1],"#e5333a","#ffb300"],
                  "line-dasharray":[1.5,1],"line-width":${linear(10 to 2, 14 to 4, 17 to 7)}}}"""
            )
            add(
                """{"id":"incidents","type":"symbol","source":"incidents","minzoom":8,
                "layout":{"icon-image":["get","icon"],"icon-allow-overlap":true,
                  "icon-size":${linear(8 to 0.6, 12 to 0.85, 15 to 1)}}}"""
            )

            // Čas jazdy pri variantoch trasy (vybraná zelenou).
            add(
                """{"id":"route-labels","type":"symbol","source":"route-labels",
                "layout":{"text-field":["get","label"],"text-font":["Noto Sans Bold"],"text-size":14,
                  "text-allow-overlap":true,"text-ignore-placement":true},
                "paint":{"text-color":["case",["==",["get","selected"],1],"#ffffff","#1f2430"],
                  "text-halo-color":["case",["==",["get","selected"],1],"${c.routeCasing}","#ffffff"],
                  "text-halo-width":4}}"""
            )

            // Služby (nabíjačky, pumpy, …); názvy až pri väčšom priblížení.
            add(
                """{"id":"pois","type":"symbol","source":"pois",
                "layout":{"icon-image":["get","icon"],"icon-anchor":"bottom","icon-allow-overlap":true,
                  "icon-size":${linear(9 to 0.7, 14 to 0.9, 17 to 1)},"symbol-sort-key":["get","rank"],
                  "text-field":["step",["zoom"],"",14,["get","name"]],"text-font":["Noto Sans Regular"],
                  "text-size":12,"text-anchor":"top","text-offset":[0,0.2],"text-max-width":9,"text-optional":true},
                "paint":{"text-color":"${c.roadLabel}","text-halo-color":"${c.halo}","text-halo-width":1.4}}"""
            )

            // Značky: semafory, radary, zastávka, cieľ, moja poloha (kompas + auto).
            add(
                """{"id":"signals","type":"symbol","source":"signals","minzoom":14,
                "layout":{"icon-image":"signal","icon-anchor":"bottom","icon-size":${linear(14 to 0.7, 17 to 1)},
                  "icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
            add(
                """{"id":"cameras","type":"symbol","source":"cameras","minzoom":11,
                "layout":{"icon-image":"camera","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
            add(
                """{"id":"via","type":"symbol","source":"via",
                "layout":{"icon-image":"pin-via","icon-anchor":"bottom","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
            // Moje miesta: hviezdička s názvom.
            add(
                """{"id":"saved","type":"symbol","source":"saved",
                "layout":{"icon-image":"pin-saved","icon-anchor":"bottom","icon-allow-overlap":true,"icon-ignore-placement":true,
                  "text-field":["get","name"],"text-font":["Noto Sans Regular"],"text-size":12,"text-anchor":"top",
                  "text-offset":[0,0.2],"text-optional":true,"text-max-width":9},
                "paint":{"text-color":"${if (dark) "#ffd27a" else "#8a5300"}","text-halo-color":"${c.halo}","text-halo-width":1.5}}"""
            )
            add(
                """{"id":"destination","type":"symbol","source":"destination",
                "layout":{"icon-image":"pin","icon-anchor":"bottom","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
            add(
                """{"id":"me-compass","type":"symbol","source":"me","filter":["==",["get","compass"],1],
                "layout":{"icon-image":"compass","icon-rotation-alignment":"map","icon-pitch-alignment":"map",
                  "icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
            add(
                """{"id":"me-car","type":"symbol","source":"me",
                "layout":{"icon-image":["get","icon"],"icon-rotate":["get","bearing"],"icon-rotation-alignment":"map",
                  "icon-pitch-alignment":"map","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
            )
        }

        val traffic = if (trafficKey == null) "" else {
            val style = if (dark) "relative0-dark" else "relative0"
            val key = java.net.URLEncoder.encode(trafficKey, "UTF-8")
            ""","traffic":{"type":"raster","tileSize":256,"minzoom":5,"maxzoom":22,"attribution":"© TomTom",
              "tiles":["https://api.tomtom.com/traffic/map/4/tile/flow/$style/{z}/{x}/{y}.png?key=$key&tileSize=512&thickness=8"]}"""
        }
        val sources = listOf(
            "route", "route-near", "alternatives", "route-labels", "incidents", "incident-lines", "lanes", "lane-marks", "crossings", "arrow", "arrowhead", "cameras",
            "signals", "pois", "via",
            "destination", "saved", "me",
        )
            .joinToString(",") { """"$it":{"type":"geojson","data":$EMPTY}""" } +
            ""","route-head":{"type":"geojson","lineMetrics":true,"data":$EMPTY}""" +
            ""","route-pulse":{"type":"geojson","lineMetrics":true,"data":$EMPTY}""" +
            ""","route-tint":{"type":"geojson","data":$EMPTY}""" + traffic +
            (if (relief && !aerial) ""","relief":{"type":"raster-dem","encoding":"terrarium","tileSize":256,"maxzoom":15,
              "attribution":"$RELIEF_CREDIT","tiles":["$RELIEF_TILES"]}""" else "") +
            if (aerial) ""","aerial":{"type":"raster","tileSize":256,"minzoom":8,"maxzoom":20,"attribution":"$AERIAL_CREDIT",
              "tiles":["$AERIAL_TILES"]}""" else ""
        val all = layers.flatMap { listOf(it) + listOfNotNull(nearCopy(it)) }

        return """{"version":8,"name":"amap-${if (dark) "night" else "day"}",
            "glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
            "sources":{"omt":${if (tiles != null) """{"type":"vector","tiles":["$tiles"],"minzoom":0,"maxzoom":14}"""
                else """{"type":"vector","url":"https://tiles.openfreemap.org/planet"}"""},$sources},
            "layers":[${(if (aerial) aerialLayers(all, dark) else all).joinToString(",")}]}"""
    }
}
