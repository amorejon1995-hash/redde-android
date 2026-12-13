package com.onyx.app.data.model

import com.onyx.app.localization.OnyxLanguage
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Les cartes qu'une réponse montre à côté de ses mots (`onyx_show`) : une carte, une liste de
 * lieux, la météo, l'heure.
 *
 * Miroir de `ReplyCard` (Echo/Models/ReplyCards:14). L'agent demande ces cartes avec l'outil
 * `onyx_show` du plugin Hermes, dont les arguments sont `{"cards": [...]}` ; l'app les lit dans
 * l'appel lui-même — en direct et quand une conversation est relue. Le format est le nôtre :
 * [ReplyCards.parse] est tolérant (un nombre en texte, un champ facultatif absent, une clé
 * inconnue) et écarte une carte ou un lieu inutilisable plutôt que l'appel entier.
 *
 * Une carte météo ou d'heure ne nomme que son lieu : le plugin (côté Hermes) cherche la prévision
 * et le fuseau et répond avec les cartes remplies, que l'app lit dans sa réponse quand elle y est ;
 * sinon la carte n'a que son lieu et n'est pas dessinée tant qu'elle n'a pas de relevé.
 */
@Serializable
sealed interface ReplyCard {

    /**
     * L'heure quelque part, dessinée en direct par le téléphone : celle d'un lieu, ou sans lieu
     * celle du téléphone lui-même.
     */
    @Serializable
    @SerialName("time")
    data class Clock(
        val place: String? = null,
        /** Un fuseau IANA (« Europe/Lisbon ») : donné, ou déduit du lieu. */
        val timeZone: String? = null,
    ) : ReplyCard {
        companion object {
            /** « Same time », « 4 hr behind », « 5½ hr ahead » : par rapport à ici. */
            fun difference(seconds: Int): String {
                if (seconds == 0) return "Same time"
                val hours = kotlin.math.abs(seconds).toDouble() / 3600.0
                val whole = hours.toInt()
                val part = hours - whole
                val fraction = mapOf(0.25 to "¼", 0.5 to "½", 0.75 to "¾")[part]
                val amount = if (part == 0.0) {
                    whole.toString()
                } else if (fraction != null) {
                    (if (whole == 0) "" else whole.toString()) + fraction
                } else {
                    String.format(Locale.US, "%.2g", hours)
                }
                return if (seconds > 0) "$amount hr ahead" else "$amount hr behind"
            }
        }
    }

    /** Des lieux sur une carte, et un chemin entre deux d'entre eux. */
    @Serializable
    @SerialName("map")
    data class Map(
        val title: String? = null,
        val places: List<Place> = emptyList(),
        val route: Route? = null,
        /** Les tracés et les zones (1.3.127, parité GeoJSON d'amont `d23253a`). */
        val shapes: List<MapShape> = emptyList(),
    ) : ReplyCard

    /** Un tracé ou une zone sur la carte : une ligne (un parcours, une frontière) ou une aire. */
    @Serializable
    data class MapShape(
        val kind: Kind,
        /** `[latitude, longitude]` dans l'ordre du tracé. */
        val points: List<List<Double>> = emptyList(),
        val name: String? = null,
    ) {
        @Serializable
        enum class Kind {
            @SerialName("line")
            LINE,

            @SerialName("area")
            AREA,
        }
    }

    /** Une liste de lieux : ce qui est proche, ce qui a été trouvé. */
    @Serializable
    @SerialName("places")
    data class Places(
        val title: String? = null,
        val places: List<Place> = emptyList(),
    ) : ReplyCard

    @Serializable
    @SerialName("weather")
    data class Weather(
        val place: String,
        /** « C » ou « F » : l'unité des nombres. */
        val units: String = "C",
        val now: Now? = null,
        val hours: List<Hour> = emptyList(),
        val days: List<Day> = emptyList(),
        val source: String? = null,
        /** Quand le relevé a été pris, dans l'heure du lieu avec son décalage. */
        val updated: String? = null,
    ) : ReplyCard {
        /** Y a-t-il quelque chose à dessiner : une carte avec son seul lieu attend sa prévision. */
        val hasReading: Boolean get() = now != null || hours.isNotEmpty() || days.isNotEmpty()

        @Serializable
        data class Now(
            val temperature: Double,
            val condition: Condition,
            val feelsLike: Double? = null,
            val high: Double? = null,
            val low: Double? = null,
            val wind: String? = null,
            val humidity: Int? = null,
            val precipitation: Int? = null,
            val summary: String? = null,
            /** Après la nuit là-bas : un ciel clair se dessine avec la lune. */
            val night: Boolean? = null,
            /** Les rafales de vent, dans la vitesse de la carte. */
            val gusts: Double? = null,
        )

        @Serializable
        data class Hour(
            val time: String,
            val temperature: Double,
            val condition: Condition,
            val precipitation: Int? = null,
            val night: Boolean? = null,
            val gusts: Double? = null,
        )

        @Serializable
        data class Day(
            val date: String,
            val high: Double,
            val low: Double,
            val condition: Condition,
            val precipitation: Int? = null,
        )
    }

    /** Un lieu tel que l'agent le connaît. Sans coordonnées, la carte n'a que son nom. */
    @Serializable
    data class Place(
        val name: String,
        val address: String? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val category: String? = null,
        /** Sur cinq. */
        val rating: Double? = null,
        val note: String? = null,
        val phone: String? = null,
        val url: String? = null,
        /** Combien ça coûte, comme l'agent l'a trouvé : « $$ ». */
        val price: String? = null,
        /** Ouvert ou non, dans les mots de l'agent (« Open until 9 PM », « Closes at 5 PM »). */
        val hours: String? = null,
        /** Ouvert à l'instant, quand l'agent l'a dit sans mots. */
        val open: Boolean? = null,
        /** Le choix de l'agent dans la liste. */
        val pick: Boolean? = null,
    ) {
        /** Les coordonnées sont-elles sur le globe ? Sinon elles valent `null`. */
        val hasCoordinate: Boolean
            get() {
                val latitude = latitude ?: return false
                val longitude = longitude ?: return false
                return latitude in -90.0..90.0 && longitude in -180.0..180.0
            }
    }

    @Serializable
    data class Route(
        /** `null` : depuis là où la personne est. */
        val from: Place? = null,
        val to: Place,
        val mode: Mode = Mode.DRIVING,
        /** Les étapes entre le départ et l'arrivée (1.3.127, parité `d23253a`). */
        val via: List<Place> = emptyList(),
    ) {
        @Serializable
        enum class Mode {
            @SerialName("driving")
            DRIVING,

            @SerialName("walking")
            WALKING,

            @SerialName("transit")
            TRANSIT,

            @SerialName("cycling")
            CYCLING,
            ;

            companion object {
                /** Lu sans tenir compte de la casse ; une valeur inconnue vaut « driving ». */
                fun fromLenient(text: String?): Mode =
                    entries.firstOrNull { it.name.equals(text?.trim(), ignoreCase = true) } ?: DRIVING
            }
        }
    }

    /** Le temps qu'il fait, lu sans exiger l'orthographe exacte du serveur. */
    @Serializable
    enum class Condition {
        @SerialName("clear")
        CLEAR,

        @SerialName("partly_cloudy")
        PARTLY_CLOUDY,

        @SerialName("cloudy")
        CLOUDY,

        @SerialName("fog")
        FOG,

        @SerialName("drizzle")
        DRIZZLE,

        @SerialName("rain")
        RAIN,

        @SerialName("heavy_rain")
        HEAVY_RAIN,

        @SerialName("thunderstorm")
        THUNDERSTORM,

        @SerialName("snow")
        SNOW,

        @SerialName("sleet")
        SLEET,

        @SerialName("hail")
        HAIL,

        @SerialName("wind")
        WIND,

        @SerialName("unknown")
        UNKNOWN,
        ;

        companion object {
            /**
             * Lu avec indulgence : « Partly cloudy », « partly-cloudy », « PARTLY_CLOUDY »,
             * « sunny », « storm ». Miroir de `Condition(lenient:)`.
             */
            fun fromLenient(text: String?): Condition {
                val key = (text ?: "").lowercase().replace('-', '_').replace(' ', '_')
                entries.firstOrNull { it.name.lowercase() == key }?.let { return it }
                return when (key) {
                    "sunny", "fair", "mostly_sunny" -> CLEAR
                    "mostly_cloudy", "partly_sunny" -> PARTLY_CLOUDY
                    "overcast" -> CLOUDY
                    "mist", "haze", "smoke" -> FOG
                    "showers", "light_rain" -> RAIN
                    "storm", "storms", "thunderstorms", "thunder" -> THUNDERSTORM
                    "light_snow", "heavy_snow", "flurries" -> SNOW
                    "freezing_rain", "ice" -> SLEET
                    "windy", "breezy" -> WIND
                    else -> UNKNOWN
                }
            }
        }
    }

    // MARK: - Les cartes du 2026-10-30/31 (miroir de ReplyCards.swift et ReplyCardsMore.swift)
    //
    // Les instants sont des millisecondes d'époque (le `Date` de la référence), les durées des
    // secondes (son `TimeInterval`) : ce que le fil enregistre reste un nombre, et le dessin
    // convertit. Tout champ a un défaut : un fil écrit par une version plus vieille se relit.

    /** Ce qu'il y a sur le calendrier, sous la réponse qui l'a lu. */
    @Serializable
    @SerialName("agenda")
    data class Agenda(
        val title: String? = null,
        val events: List<Event> = emptyList(),
        /** Les jours demandés (« 2026-10-30 »), montrés même sans rien dessus. */
        val days: List<String> = emptyList(),
        /** D'où viennent les événements quand ce n'est pas le calendrier (« From your email »). */
        val source: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Event(
            val title: String,
            val start: Long,
            val end: Long? = null,
            val allDay: Boolean = false,
            /** Son jour sur ce téléphone (« 2026-10-30 »). */
            val day: String,
            val location: String? = null,
            val calendar: String? = null,
            val notes: String? = null,
            /** La couleur de son calendrier, comme l'outil l'a donnée (« #F7C204 »). */
            val color: String? = null,
        )

        /** Les jours à dessiner dans l'ordre, chacun avec ses événements : toute la journée d'abord, puis par début. */
        val byDay: List<Pair<String, List<Event>>>
            get() {
                val all = (days.toSet() + events.map { it.day }).sorted()
                return all.map { day ->
                    day to events.filter { it.day == day }.sortedWith(
                        compareBy({ !it.allDay }, { it.start }, { it.title }),
                    )
                }
            }
    }

    /** Des choses à acheter : les produits, le choix de l'agent d'abord et plus grand. */
    @Serializable
    @SerialName("purchase")
    data class Purchase(
        val title: String? = null,
        val items: List<Product> = emptyList(),
        val note: String? = null,
        /** Ce que le choix coûte d'habitude, quand l'agent l'a trouvé. */
        val usual: Double? = null,
    ) : ReplyCard {
        /** Celui montré premier et plus grand : le choix de l'agent, sinon le premier. */
        val lead: Int get() = items.indexOfFirst { it.pick }.takeIf { it >= 0 } ?: 0
        val hasPick: Boolean get() = items.any { it.pick }

        /** Quand la page du plus récent de ses produits a été lue. */
        val checked: Long? get() = items.mapNotNull { it.checked }.maxOrNull()

        @Serializable
        data class Product(
            val name: String,
            val brand: String? = null,
            /** Ce qu'il coûte, en nombre ; ou, quand les mots de l'agent n'en sont pas un, ses mots. */
            val price: Double? = null,
            val priceWords: String? = null,
            /** Un code ISO (« USD ») : donné, ou dit par le signe du prix ; null, celui de la personne. */
            val currency: String? = null,
            /** Ce qu'il coûtait avant la vente : seulement au-dessus de [price]. */
            val wasPrice: Double? = null,
            /** Sur cinq. */
            val rating: Double? = null,
            val reviews: Int? = null,
            /** Où il se vend (« Best Buy »). */
            val retailer: String? = null,
            val url: String? = null,
            /** Sa photo, https seulement ; montrée seulement avec les aperçus de liens. */
            val image: String? = null,
            /** Le choix de l'agent : un au plus. */
            val pick: Boolean = false,
            /** Un mot dessus (« Best overall », « Best value »). */
            val badge: String? = null,
            /** Pourquoi il est là, en une ligne. */
            val why: String? = null,
            val pros: List<String> = emptyList(),
            val cons: List<String> = emptyList(),
            val specs: List<Spec> = emptyList(),
            val availability: Availability? = null,
            /** Quand le plugin a lu la page de son magasin. */
            val checked: Long? = null,
        )

        @Serializable
        enum class Availability {
            @SerialName("in_stock")
            IN_STOCK,

            @SerialName("out_of_stock")
            OUT_OF_STOCK,
            ;

            companion object {
                /** Lu depuis les mots d'un magasin (« In stock », « Sold out », schema.org…). */
                fun fromSaid(said: String): Availability? {
                    val plain = said.lowercase().split("/").lastOrNull().orEmpty().filter { it.isLetter() }
                    return when (plain) {
                        "instock", "available", "limitedavailability", "instoreonly", "onlineonly", "yes", "true" -> IN_STOCK
                        "outofstock", "soldout", "unavailable", "discontinued", "currentlyunavailable", "no", "false" -> OUT_OF_STOCK
                        else -> if (plain.startsWith("only") && plain.endsWith("leftinstock")) IN_STOCK else null
                    }
                }
            }
        }

        @Serializable
        data class Spec(val name: String, val value: String)
    }

    /** Les appareils de la maison, comme Home Assistant les dit après ce que l'agent a fait. */
    @Serializable
    @SerialName("home")
    data class Home(
        val title: String? = null,
        val devices: List<Device> = emptyList(),
    ) : ReplyCard {
        @Serializable
        data class Device(
            val name: String,
            val area: String? = null,
            val kind: Kind = Kind.SENSOR,
            /** Comme Home Assistant le dit : « on », « off », « open », « closed », « locked », « heat », « 21.5 ». */
            val state: String? = null,
            /** De 0 à 100. */
            val brightness: Int? = null,
            /** Ce qu'il lit maintenant (la pièce d'un thermostat, la valeur d'un capteur). */
            val temperature: Double? = null,
            /** Ce à quoi un thermostat est réglé. */
            val target: Double? = null,
            val unit: String? = null,
            /** L'identifiant Home Assistant (« light.kitchen »), pour que le message nomme le bon. */
            val entity: String? = null,
        ) {
            /** Allumé, ouvert, déverrouillé ou en lecture : ce que son interrupteur montre. */
            val isOn: Boolean
                get() = (state ?: "").lowercase() in setOf(
                    "on", "open", "opening", "unlocked", "unlocking", "playing", "heat", "cool",
                    "heat_cool", "auto", "dry", "fan_only", "home",
                )

            /** L'ouvrir laisserait entrer quelqu'un : Redde demande d'abord. */
            val risky: Boolean
                get() {
                    val said = ((entity ?: "") + " " + name).lowercase()
                    return kind == Kind.LOCK ||
                        (kind == Kind.COVER && (said.contains("garage") || said.startsWith("homekit:door:") || said.startsWith("homekit:window:")))
                }

            @Serializable
            enum class Kind {
                @SerialName("light")
                LIGHT,

                @SerialName("switch")
                SWITCH,

                @SerialName("climate")
                CLIMATE,

                @SerialName("cover")
                COVER,

                @SerialName("lock")
                LOCK,

                @SerialName("sensor")
                SENSOR,

                @SerialName("fan")
                FAN,

                @SerialName("media")
                MEDIA;

            companion object {
                /** Un genre comme les domaines de Home Assistant et les agents le nomment. */
                fun kind(said: String?, entity: String?): Kind {
                    val word = (said ?: entity?.substringBefore('.') ?: "").lowercase()
                    entries.firstOrNull { it.name.lowercase() == word }?.let { return it }
                    return when (word) {
                        "lights", "lamp", "bulb" -> LIGHT
                        "plug", "outlet", "input_boolean" -> SWITCH
                        "thermostat", "hvac", "heater", "ac", "water_heater" -> CLIMATE
                        "garage", "garage_door", "door", "blind", "blinds", "shade", "shades", "curtain", "window" -> COVER
                        "binary_sensor", "temperature", "humidity" -> SENSOR
                        "media_player", "speaker", "tv" -> MEDIA
                        else -> SENSOR
                    }
                }
            }
        }
        }
    }

    /** Ce que l'agent a programmé pour revenir : un rappel, un minuteur, une alarme, un message. */
    @Serializable
    @SerialName("reminder")
    data class Reminder(
        val title: String,
        val kind: Kind = Kind.REMINDER,
        /** Quand ça sonne (un minuteur : quand il finit), en millisecondes d'époque. */
        val at: Long? = null,
        /** Quand, dans les mots de l'agent, quand il n'a donné aucune heure lisible. */
        @SerialName("when")
        val when_: String? = null,
        /** Comment ça se répète, en mots (« Every Monday at 9 AM »). */
        val repeats: String? = null,
        /** Où ça vit (« Hermes », « Reminders », « an alarm on this iPhone »). */
        val place: String? = null,
        /** L'identifiant que l'outil de l'agent lui a donné, pour le nommer en retour. */
        val id: String? = null,
        /** La longueur d'un minuteur, en secondes, pour son anneau. */
        val duration: Double? = null,
    ) : ReplyCard {
        /** Appuyé sur quelque chose qu'un outil a posé : l'identifiant de son travail ou de son alarme. */
        val isSet: Boolean get() = id != null

        @Serializable
        enum class Kind {
            @SerialName("reminder")
            REMINDER,

            @SerialName("timer")
            TIMER,

            @SerialName("alarm")
            ALARM,

            @SerialName("schedule")
            SCHEDULE,
        }
    }

    /** Deux à quatre choses côte à côte, et le verdict de l'agent. */
    @Serializable
    @SerialName("compare")
    data class Comparison(
        val title: String? = null,
        val options: List<Option> = emptyList(),
        val rows: List<Row> = emptyList(),
        val verdict: String? = null,
        /** L'option que l'agent choisit, par sa place. */
        val pick: Int? = null,
    ) : ReplyCard {
        @Serializable
        data class Option(
            val name: String,
            val pros: List<String> = emptyList(),
            val cons: List<String> = emptyList(),
        )

        @Serializable
        data class Row(
            val criterion: String,
            /** Une par option, « » où l'agent n'en a pas donné. */
            val values: List<String> = emptyList(),
            /** La meilleure, par sa place. */
            val best: Int? = null,
        )
    }

    /** Un match, ou quelques-uns : les équipes, le score, où ça en est. */
    @Serializable
    @SerialName("score")
    data class Scores(
        val games: List<Game> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Game(
            val league: String? = null,
            val home: Team,
            val away: Team,
            val status: Status = Status.UPCOMING,
            /** « Q3 », « 2nd half », « Top 7th ». */
            val period: String? = null,
            /** « 4:12 ». */
            val clock: String? = null,
            val start: Long? = null,
            val venue: String? = null,
            val broadcast: String? = null,
        ) {
            /** Le camp devant à la fin, quand c'est terminé. */
            val winner: Team.Side?
                get() {
                    if (status != Status.FINAL) return null
                    val a = away.score ?: return null
                    val h = home.score ?: return null
                    if (a == h) return null
                    return if (a > h) Team.Side.AWAY else Team.Side.HOME
                }

            @Serializable
            enum class Status {
                @SerialName("final")
                FINAL,

                @SerialName("live")
                LIVE,

                @SerialName("upcoming")
                UPCOMING,
            }
        }

        @Serializable
        data class Team(
            val name: String,
            val short: String? = null,
            /** « #0077C0 ». */
            val color: String? = null,
            val score: Int? = null,
            val record: String? = null,
        ) {
            /** « ORL », sinon les premières lettres du nom (« Orlando Magic » OM). */
            val mark: String
                get() {
                    short?.let { return it.take(4).uppercase() }
                    val words = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
                    return words.take(2).mapNotNull { it.firstOrNull() }.joinToString("").uppercase()
                }

            enum class Side { HOME, AWAY }
        }
    }

    /** Une recette : ses temps, ses parts, ses ingrédients à cocher, ses étapes numérotées. */
    @Serializable
    @SerialName("recipe")
    data class Recipe(
        val title: String,
        val summary: String? = null,
        val image: String? = null,
        val source: String? = null,
        val url: String? = null,
        /** En secondes. */
        val prep: Double? = null,
        val cook: Double? = null,
        val total: Double? = null,
        /** Pour combien c'est écrit : les quantités sont pour ce nombre. */
        val servings: Int? = null,
        val ingredients: List<Ingredient> = emptyList(),
        val steps: List<String> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        /** Le temps en tout : comme donné, sinon préparation et cuisson ensemble. */
        val allTime: Double?
            get() = total ?: if (prep != null || cook != null) (prep ?: 0.0) + (cook ?: 0.0) else null

        @Serializable
        data class Ingredient(
            /** Combien, pour les parts de la recette (« 2 » de « 2 cups flour ») ; null : rien à échelonner. */
            val amount: Double? = null,
            /** Le haut d'une fourchette (« 2–3 cloves »). */
            val upTo: Double? = null,
            val unit: String? = null,
            val name: String,
            val section: String? = null,
        )
    }

    /** Un colis en route : ce qu'il contient, qui l'apporte, où il en est. */
    @Serializable
    @SerialName("delivery")
    data class Delivery(
        val title: String? = null,
        val from: String? = null,
        val carrier: String? = null,
        val tracking: String? = null,
        val url: String? = null,
        val stage: Stage = Stage.SHIPPED,
        /** Les mots du transporteur pour où ça en est (« In transit »). */
        val status: String? = null,
        /** Bloqué : un essai raté, un retard, la douane, un retour. */
        val problem: Boolean = false,
        /** Quand ça doit venir : un jour, ou une heure. */
        val expected: Long? = null,
        val expectedAllDay: Boolean = true,
        /** La même chose dans les mots de l'agent, quand il n'a donné aucune date. */
        val expectedWords: String? = null,
        /** « By 8 PM », « 10 AM – 2 PM ». */
        val window: String? = null,
        val deliveredAt: Long? = null,
        /** Le scan le plus récent d'abord. */
        val events: List<Scan> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        @Serializable
        enum class Stage {
            @SerialName("ordered")
            ORDERED,

            @SerialName("shipped")
            SHIPPED,

            @SerialName("out_for_delivery")
            OUT_FOR_DELIVERY,

            @SerialName("delivered")
            DELIVERED,
        }

        @Serializable
        data class Scan(
            val text: String,
            val place: String? = null,
            val at: Long? = null,
        )
    }

    /** Un vol, ou les vols d'un voyage empilés. */
    @Serializable
    @SerialName("flight")
    data class Trip(
        val title: String? = null,
        val legs: List<Flight> = emptyList(),
        /** Le code de la réservation (« ABC123 »). */
        val confirmation: String? = null,
        val note: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Flight(
            val airline: String? = null,
            /** « TP 238 ». */
            val number: String? = null,
            val from: Airport,
            val to: Airport,
            val departs: Time? = null,
            val arrives: Time? = null,
            /** Comme estimé maintenant, ou comme c'est arrivé, quand ça diffère. */
            val departsNew: Time? = null,
            val arrivesNew: Time? = null,
            val status: Status = Status.SCHEDULED,
            /** Les mots de la compagnie, quand ils disent plus (« Gate closing »). */
            val statusWords: String? = null,
            val seat: String? = null,
            /** En secondes. */
            val duration: Double? = null,
            val aircraft: String? = null,
        ) {
            /** Combien de temps en l'air : comme donné, sinon depuis ses heures. */
            val flightTime: Double?
                get() {
                    duration?.let { return it }
                    val off = (departsNew ?: departs)?.date ?: return null
                    val on = (arrivesNew ?: arrives)?.date ?: return null
                    return if (on > off) (on - off) / 1000.0 else null
                }

            @Serializable
            enum class Status {
                @SerialName("scheduled")
                SCHEDULED,

                @SerialName("on_time")
                ON_TIME,

                @SerialName("delayed")
                DELAYED,

                @SerialName("boarding")
                BOARDING,

                @SerialName("departed")
                DEPARTED,

                @SerialName("landed")
                LANDED,

                @SerialName("cancelled")
                CANCELLED,

                @SerialName("diverted")
                DIVERTED,
            }
        }

        @Serializable
        data class Airport(
            /** Son code IATA (« LIS »). */
            val code: String? = null,
            val city: String? = null,
            val name: String? = null,
            val terminal: String? = null,
            val gate: String? = null,
            val latitude: Double? = null,
            val longitude: Double? = null,
        ) {
            /** Ce par quoi Maps l'ouvre, seulement là où c'est un vrai lieu ; sinon null, et ce n'est pas un lien. */
            val mapsQuery: String?
                get() {
                    val latitude = latitude
                    val longitude = longitude
                    if (latitude != null && longitude != null && latitude in -90.0..90.0 && longitude in -180.0..180.0) {
                        return "$latitude,$longitude"
                    }
                    val code = code ?: return null
                    if (!Regex("[A-Z]{3}").matches(code)) return null
                    val named = name ?: city ?: return null
                    return if (named.lowercase().contains("airport")) "$named ($code)" else "$named Airport ($code)"
                }
        }

        /** Un moment et l'heure dans laquelle il a été écrit : celle de l'aéroport. */
        @Serializable
        data class Time(
            val date: Long,
            /** Les secondes depuis GMT comme écrites ; null : dans [zone], ou celle du téléphone. */
            val offsetSeconds: Int? = null,
            val zone: String? = null,
        ) {
            /** Le fuseau dans lequel l'heure se lit : le nommé, sinon le décalage écrit, sinon celui du téléphone. */
            val zoneId: java.time.ZoneId
                get() = zone?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
                    ?: offsetSeconds?.let { java.time.ZoneOffset.ofTotalSeconds(it) }
                    ?: java.time.ZoneId.systemDefault()
        }
    }

    /** Un film ou une série, ou quelques-uns : le choix de l'agent plus grand. */
    @Serializable
    @SerialName("show")
    data class Shows(
        val title: String? = null,
        val items: List<Title> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        /** Celui montré premier et plus grand : le choix de l'agent, sinon le premier. */
        val lead: Int get() = items.indexOfFirst { it.pick }.takeIf { it >= 0 } ?: 0

        @Serializable
        data class Title(
            val name: String,
            val year: Int? = null,
            /** La dernière année d'une série : avec [year], « 2019–2023 ». */
            val endYear: Int? = null,
            val format: Format? = null,
            val poster: String? = null,
            /** L'affiche publique, à côté d'une affiche du réseau de la personne. */
            val backupPoster: String? = null,
            val ratings: List<Rating> = emptyList(),
            /** En secondes. */
            val runtime: Double? = null,
            val seasons: Int? = null,
            val genres: List<String> = emptyList(),
            val overview: String? = null,
            /** Où le regarder : les noms des services, en mots. */
            val watch: List<String> = emptyList(),
            val url: String? = null,
            val trailer: String? = null,
            /** Son réalisateur ou son créateur. */
            val by: String? = null,
            val cast: List<String> = emptyList(),
            val pick: Boolean = false,
        ) {
            @Serializable
            enum class Format {
                @SerialName("movie")
                MOVIE,

                @SerialName("series")
                SERIES,
            }
        }

        @Serializable
        data class Rating(
            /** « IMDb », « Rotten Tomatoes » ; null où l'agent ne l'a pas dit. */
            val source: String? = null,
            val value: String,
        )
    }

    /** Une quantité dans d'autres unités, ou une autre monnaie. */
    @Serializable
    @SerialName("conversion")
    data class Conversion(
        val title: String? = null,
        val amount: Double,
        /** De quoi et vers quoi : une unité comme écrite (« mi », « °F »), ou le code ISO d'une monnaie. */
        val from: String,
        val to: String,
        /** La réponse de l'agent, pour les unités que le téléphone ne connaît pas. */
        val result: Double? = null,
        /** Pour une monnaie : un [from] en [to], comme l'agent l'a trouvé, et quand. */
        val rate: Double? = null,
        val asOf: Long? = null,
        val asOfWords: String? = null,
        val source: String? = null,
        /** D'autres valeurs que l'agent a données (« 1 cup: 240 ml »). */
        val rows: List<Row> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Row(val label: String, val value: String)

        val isCurrency: Boolean
            get() = ReplyCards.currencyCode(from) != null && ReplyCards.currencyCode(to) != null

        /** Les deux unités connues du téléphone et d'une même sorte, ou null. */
        val units: Pair<ConversionUnit, ConversionUnit>?
            get() {
                if (isCurrency) return null
                val a = ConversionUnit.of(from) ?: return null
                val b = ConversionUnit.of(to) ?: return null
                return if (a.kind == b.kind) a to b else null
            }

        /** [amount] en [to] : calculé par le téléphone pour les unités connues, au taux de l'agent pour une monnaie. */
        fun convert(value: Double): Double? {
            if (isCurrency) return rate?.let { value * it }
            units?.let { (a, b) -> return b.fromBase(a.toBase(value)) }
            val result = result ?: return null
            if (amount == 0.0) return null
            return result / amount * value
        }
    }

    /** Le prix d'une action, ou de quelques-unes. */
    @Serializable
    @SerialName("stock")
    data class Quotes(
        val items: List<Quote> = emptyList(),
        val note: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Quote(
            val symbol: String,
            val name: String? = null,
            val exchange: String? = null,
            val price: Double,
            /** Un code ISO ; null, celui de la personne. */
            val currency: String? = null,
            /** Depuis la dernière clôture, et en pourcentage (1.2 vaut 1,2 %). */
            val change: Double? = null,
            val percent: Double? = null,
            val open: Double? = null,
            val low: Double? = null,
            val high: Double? = null,
            val yearLow: Double? = null,
            val yearHigh: Double? = null,
            val marketCap: Double? = null,
            val volume: Double? = null,
            /** Quand le prix a été lu, et s'il est différé. */
            val asOf: Long? = null,
            val asOfWords: String? = null,
            val delayed: Boolean? = null,
            /** « Closed », « After hours », « Pre-market ». */
            val market: String? = null,
            /** Les prix du jour dans l'ordre, pour sa ligne. */
            val points: List<Double> = emptyList(),
            val url: String? = null,
        ) {
            /** En hausse (1), en baisse (−1) ou plat (0) depuis la dernière clôture. */
            val direction: Int
                get() {
                    val moved = change ?: percent ?: 0.0
                    return if (moved > 0) 1 else if (moved < 0) -1 else 0
                }
        }
    }

    /** Ce que l'agent a préparé à envoyer, acheter, réserver ou changer : modifiable, puis le bouton. */
    @Serializable
    @SerialName("review")
    data class Review(
        val title: String,
        val action: String,
        val fields: List<Field> = emptyList(),
        val note: String? = null,
        val kind: Kind? = null,
        /** Une ligne sous son titre, quand l'agent en donne une. */
        val subtitle: String? = null,
        /** Un courriel que le plugin a rédigé : envoyé tel quel, par son hash. */
        val draft: MailDraft? = null,
    ) : ReplyCard {
        @Serializable
        enum class Kind {
            @SerialName("email")
            EMAIL,

            @SerialName("message")
            MESSAGE,

            @SerialName("event")
            EVENT,

            @SerialName("purchase")
            PURCHASE,

            @SerialName("other")
            OTHER,
            ;

            companion object {
                /** Lu avec indulgence : « Email », « e-mail », « text », « booking » ; null pour ce qu'on ne peut pas placer. */
                fun fromLenient(text: String?): Kind? {
                    val key = (text ?: "").lowercase().trim()
                    entries.firstOrNull { it.name.lowercase() == key }?.let { return it }
                    return when (key) {
                        "e-mail", "mail", "gmail" -> EMAIL
                        "text", "sms", "imessage", "chat", "dm" -> MESSAGE
                        "calendar", "meeting", "appointment", "invite", "invitation" -> EVENT
                        "booking", "reservation", "order", "payment", "buy" -> PURCHASE
                        else -> null
                    }
                }
            }
        }

        /** Son genre tel que dit, sinon d'après les étiquettes de ses champs. */
        val shownKind: Kind
            get() {
                kind?.let { return it }
                val labels = fields.map { plain(it.label) }
                val to = labels.indexOfFirst { it in toLabels }
                if (labels.any { it in subjectLabels } || labels.any { it == "cc" || it == "bcc" }) return Kind.EMAIL
                if (to >= 0 && labels.any { it in bodyLabels }) {
                    return if (fields[to].value.contains("@")) Kind.EMAIL else Kind.MESSAGE
                }
                if (labels.any { it in purchaseLabels }) return Kind.PURCHASE
                if (labels.any { it in eventLabels }) return Kind.EVENT
                return Kind.OTHER
            }

        /** Où sont les parties d'un message parmi les champs : à qui, son sujet, son corps ; le reste en rangées. */
        val layout: Layout
            get() {
                val all = fields.indices.toList()
                if (shownKind != Kind.EMAIL && shownKind != Kind.MESSAGE) return Layout(rows = all)
                val labels = fields.map { plain(it.label) }
                val to = labels.indexOfFirst { it in toLabels }.takeIf { it >= 0 }
                val subject = labels.indexOfFirst { it in subjectLabels }.takeIf { it >= 0 }
                val body = labels.indexOfFirst { it in bodyLabels }.takeIf { it >= 0 }
                    ?: all.lastOrNull { it != to && it != subject && fields[it].long }
                return Layout(
                    to = to,
                    subject = subject,
                    body = body,
                    rows = all.filter { it != to && it != subject && it != body },
                )
            }

        /** Les initiales d'une personne pour sa marque (« Ana Okafor » AO, « ana@example.com » A). */
        companion object {
            fun initials(to: String): String {
                var name = to.split(",").firstOrNull() ?: to
                name.indexOf('<').takeIf { it >= 0 }?.let { name = name.substring(0, it) }
                if (!name.contains(" ") && name.contains("@")) name = name.substringBefore("@")
                val words = name.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
                val letters = listOfNotNull(words.firstOrNull(), words.getOrNull(1)?.takeIf { words.size > 1 }?.let { words.last() })
                    .mapNotNull { it.firstOrNull() }
                return letters.joinToString("").uppercase()
            }

            private fun plain(label: String): String =
                label.lowercase().trim().trim { !it.isLetterOrDigit() }

            private val toLabels = setOf("to", "recipient", "recipients", "send to")
            private val subjectLabels = setOf("subject", "re")
            private val bodyLabels = setOf("body", "message", "text", "content")
            private val eventLabels = setOf("when", "date", "time", "start", "starts", "where", "location", "attendees", "invitees")
            private val purchaseLabels = setOf("price", "total", "cost", "amount", "payment", "pay with", "card", "quantity")
        }

        @Serializable
        data class Layout(
            val to: Int? = null,
            val subject: Int? = null,
            val body: Int? = null,
            val rows: List<Int> = emptyList(),
        )
    }

    /** Un champ d'une carte de révision ou d'une autre : son étiquette et sa valeur, modifiables. */
    @Serializable
    data class Field(
        val label: String,
        val value: String,
        /** Le corps d'un message : plusieurs lignes. */
        val long: Boolean = false,
    )

    /** Un courriel rédigé par le plugin : envoyé seulement tel qu'approuvé, par son hash. */
    @Serializable
    data class MailDraft(
        val id: String,
        val to: List<String> = emptyList(),
        val cc: List<String> = emptyList(),
        val subject: String = "",
        val body: String = "",
        val replyTo: String? = null,
        val account: String? = null,
        val hash: String,
    )

    /** Ce qu'ils sont sur le point de faire et les actions que l'agent propose pour cela. */
    @Serializable
    @SerialName("plan")
    data class Plan(
        val title: String,
        val subtitle: String? = null,
        val note: String? = null,
        val actions: List<Action> = emptyList(),
    ) : ReplyCard {
        @Serializable
        data class Action(
            val title: String,
            val why: String? = null,
            /** Quand c'est pour plus tard ; null, maintenant. */
            val at: Long? = null,
            /** Son heure comme l'agent l'a écrite, renvoyée telle quelle. */
            @SerialName("when")
            val when_: String? = null,
            /** Ce que l'agent ferait, comme la personne le lui demanderait. */
            val request: String,
            /** Le pari de l'agent sur ce qu'ils voudront à coup sûr : coché au départ. */
            val picked: Boolean = false,
        )
    }

    /** Des choses parmi lesquelles choisir : une, ou plusieurs. */
    @Serializable
    @SerialName("choice")
    data class Choice(
        val title: String? = null,
        val options: List<Option> = emptyList(),
        val multiple: Boolean = false,
    ) : ReplyCard

    @Serializable
    data class Option(
        val title: String,
        val detail: String? = null,
        /** Sa photo, par https. */
        val image: String? = null,
    )

    /** Une liste à cocher (une liste de bagages ou de courses), en sections quand l'agent la groupe. */
    @Serializable
    @SerialName("checklist")
    data class Checklist(
        val title: String,
        val items: List<Item> = emptyList(),
        /** Un emoji pour son en-tête (« 🏕️ »). */
        val emoji: String? = null,
        /** Une ligne sous son titre, et ce que faire un élément est (« packed »), quand l'agent les donne. */
        val subtitle: String? = null,
        val verb: String? = null,
    ) : ReplyCard {
        @Serializable
        data class Item(
            val text: String,
            val done: Boolean = false,
            val section: String? = null,
            /** Un mot à côté (« ×2 », « SPF 50 »). */
            val note: String? = null,
        )

        /** Ses sections dans l'ordre, chacune avec les places de ses éléments dans [items]. */
        val sections: List<Pair<String?, List<Int>>>
            get() {
                val out = mutableListOf<Pair<String?, MutableList<Int>>>()
                items.forEachIndexed { index, item ->
                    val found = out.indexOfFirst { it.first == item.section }
                    if (found >= 0) out[found].second.add(index) else out.add(item.section to mutableListOf(index))
                }
                return out.map { it.first to it.second.toList() }
            }
    }

    /** Quelques détails dont l'agent a besoin d'un coup. */
    @Serializable
    @SerialName("form")
    data class Form(
        val title: String,
        val action: String,
        val fields: List<Entry> = emptyList(),
    ) : ReplyCard {
        @Serializable
        data class Entry(
            val label: String,
            val kind: Kind = Kind.TEXT,
            val value: String = "",
            val options: List<String> = emptyList(),
            val required: Boolean = false,
        ) {
            @Serializable
            enum class Kind {
                @SerialName("text")
                TEXT,

                @SerialName("long")
                LONG,

                @SerialName("number")
                NUMBER,

                @SerialName("date")
                DATE,

                @SerialName("time")
                TIME,

                @SerialName("toggle")
                TOGGLE,

                @SerialName("choice")
                CHOICE,
            }
        }
    }

    /** Une clé qu'un bot a demandée (`request_secret`) : laquelle, pour quel profil, pourquoi. */
    @Serializable
    @SerialName("key")
    data class KeyAsk(
        val id: String,
        val name: String,
        val profile: String = "default",
        val why: String = "",
    ) : ReplyCard

    /** La boîte de réception, triée par le plugin : ses piles, leurs comptes, quelques courriels chacune. */
    @Serializable
    @SerialName("inbox")
    data class Inbox(
        val account: String? = null,
        val title: String? = null,
        val buckets: List<Pile> = emptyList(),
    ) : ReplyCard {
        @Serializable
        data class Pile(
            /** Le nom de la pile comme `redde_mail` la nomme (« needs_reply », « p-… »). */
            val bucket: String,
            val count: Int,
            val threads: List<Row> = emptyList(),
        )

        @Serializable
        data class Row(
            val id: String,
            val from: String = "",
            val subject: String,
            val summary: String? = null,
            val unread: Boolean = false,
        )
    }
}

/**
 * Les cartes d'une réponse, lues de l'appel (`onyx_show`).
 *
 * Miroir de `ReplyCards` (Echo/Models/ReplyCards:135) : [tool], les bornes, [parse] tolérant,
 * [cards] depuis un appel ou depuis une étape d'outil, et [resolve] pour une conversation relue.
 */
object ReplyCards {
    /** L'outil du plugin Redde qui les montre (le plugin 1.62.0 l'enregistre sous ce nom). */
    const val tool: String = "redde_show"

    /** Le nom que les versions d'avant le renommage donnaient à l'outil : encore lu, en alias. */
    const val legacyTool: String = "onyx_show"

    /** L'outil par lequel un bot demande une clé : sa réponse devient la carte où la clé se colle. */
    const val keyTool: String = "request_secret"
    const val maxCards: Int = 4
    const val maxPlaces: Int = 12

    /** Les tracés d'une carte (1.3.127) ; les arrêts d'une route, bornés comme les lieux. */
    const val maxShapes: Int = 20
    const val maxStops: Int = 10

    /** Une étape porte-t-elle des cartes (l'outil qui les montre, ou celui qui demande une clé) ? */
    fun carriesCards(name: String): Boolean = name == tool || name == legacyTool || name == keyTool

    /** D'où viennent les prévisions que le plugin cherche, créditées sur la carte. */
    const val lookedUpSource: String = "Open-Meteo.com"

    /**
     * Les cartes qu'un appel demande : `null` quand ce n'est pas l'appel de l'outil, une liste vide
     * quand aucune de ses cartes n'est utilisable.
     */
    fun cards(fromCall: String, args: JsonElement?): List<ReplyCard>? {
        if (fromCall != tool && fromCall != legacyTool) return null
        return parse(args)
    }

    /**
     * Les mêmes depuis une étape dont les arguments ont été gardés en JSON ([ToolActivity.args]).
     * La réponse du plugin, quand elle est lisible, porte les cartes remplies (le plugin 1.7.0 y
     * met la météo et l'heure cherchées) et prime sur ce que l'agent a écrit.
     */
    fun cards(from: ToolActivity): List<ReplyCard>? {
        if (from.name == keyTool) return keyCard(from)
        if ((from.name != tool && from.name != legacyTool) || from.status == ToolStatus.FAILED) return null
        val answer = from.output?.let(::parseJson)
        if (answer is JsonObject && answer["cards"] is JsonArray) return parse(answer)
        val text = from.args ?: return null
        val args = parseJson(text) ?: return null
        return parse(args)
    }

    /**
     * La carte d'une demande de clé, depuis la réponse du plugin à l'appel : seule une demande
     * qu'il a prise (une avec un identifiant) en a une. La réponse ne porte aucune clé : il n'y
     * en a pas encore.
     */
    fun keyCard(from: ToolActivity): List<ReplyCard>? {
        if (from.status == ToolStatus.FAILED) return null
        val answer = from.output?.let(::parseJson) as? JsonObject ?: return null
        val id = text(answer["id"]) ?: return null
        val name = text(answer["name"]) ?: return null
        return listOf(
            ReplyCard.KeyAsk(
                id = id,
                name = name,
                profile = text(answer["profile"]) ?: "default",
                why = text(answer["why"]) ?: "",
            ),
        )
    }

    /**
     * Les cartes de chaque réponse qui n'en a pas encore, depuis ses étapes : une conversation relue
     * (l'appel d'outil s'y trouve, la carte n'y était pas forcément enregistrée).
     */
    fun resolve(messages: List<ChatMessage>): List<ChatMessage> {
        if (messages.none { it.role == Role.ASSISTANT && it.cards == null && it.tools.isNotEmpty() }) return messages
        return messages.map { message ->
            if (message.role == Role.ASSISTANT && message.cards == null) {
                val found = cards(ofSteps = message.tools)
                if (found.isNotEmpty()) message.copy(cards = found) else message
            } else {
                message
            }
        }
    }

    /** Toutes les cartes que ces étapes demandent, dans l'ordre, bornées à [maxCards]. */
    fun cards(ofSteps: List<ToolActivity>): List<ReplyCard> =
        ofSteps.mapNotNull(::cards).flatten().take(maxCards)

    /** Le texte d'un outil (`ToolActivity.args`) lu comme du JSON, ou `null`. */
    fun parseJson(text: String?): JsonElement? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return runCatching { kotlinx.serialization.json.Json.parseToJsonElement(trimmed) }.getOrNull()
    }

    /** Les unités de température que lit la personne de ce téléphone : « F » ou « C ». */
    fun preferredUnits(locale: Locale = OnyxLanguage.preferred): String =
        if (fahrenheitCountries.contains(locale.country.uppercase(Locale.US))) "F" else "C"

    /**
     * Les pays dont le système de mesure est l'impérial (le `measurementSystem == .us` de la référence, que
     * `UnitTemperature(forLocale:usage:.weather)` suit) : la température s'y écrit en Fahrenheit.
     */
    private val fahrenheitCountries = setOf(
        "US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH", "GU", "PR", "VI", "AS", "MP",
    )

    fun parse(args: JsonElement?): List<ReplyCard> {
        val body = args as? JsonObject
        val list = body?.get("cards") as? JsonArray
            ?: if (body?.get("type") != null && body["type"] !is JsonNull) listOf(body) else emptyList()
        return list.mapNotNull(::card).take(maxCards)
    }

    // MARK: - Lire une carte

    /** Une carte, ou `null` si son type est inconnu ou ce qu'elle porte ne peut pas être dessiné. */
    fun card(value: JsonElement): ReplyCard? {
        val body = value as? JsonObject ?: return null
        return when (text(body["type"])?.lowercase(Locale.US)) {
            "map" -> {
                val places = placeList(body["places"] ?: body["pins"])
                val route = route(body["route"])
                val shapes = shapes(body["shapes"])
                if (places.isEmpty() && route == null && shapes.isEmpty()) null
                else ReplyCard.Map(title = text(body["title"]), places = places, route = route, shapes = shapes)
            }

            "places", "place" -> {
                var places = placeList(body["places"])
                if (places.isEmpty()) place(body["place"] ?: body)?.let { places = listOf(it) }
                if (places.isEmpty()) null else ReplyCard.Places(title = text(body["title"]), places = places)
            }

            "weather" -> weather(body)

            "time", "clock" -> {
                // Un fuseau qui n'en est pas un est laissé de côté plutôt que d'être remplacé en
                // silence par GMT (java.util.TimeZone le fait) : la carte montrerait la mauvaise heure.
                val asked = text(body["timezone"] ?: body["time_zone"] ?: body["timeZone"])
                val zone = asked?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }?.id
                val place = text(body["place"] ?: body["location"])?.take(80)
                ReplyCard.Clock(place = place, timeZone = zone)
            }

            "agenda", "calendar", "events", "schedule" -> agendaCard(body)
            "purchase", "products", "shopping", "buy" -> purchaseCard(body)
            "home", "devices", "device" -> homeCard(body)
            "reminder", "timer", "alarm", "schedule_message", "scheduled" -> reminderCard(body)
            "compare", "comparison" -> comparisonCard(body)
            "score", "scores", "game", "games" -> scoresCard(body)
            "recipe", "recipes", "cooking" -> recipeCard(body)
            "delivery", "package", "parcel", "tracking", "shipment" -> deliveryCard(body)
            "flight", "flights", "trip", "itinerary" -> tripCard(body)
            "show", "shows", "movie", "movies", "film", "films", "series", "tv" -> showsCard(body)
            "conversion", "convert", "units", "currency", "exchange" -> conversionCard(body)
            "stock", "stocks", "quote", "quotes", "ticker" -> quotesCard(body)
            "inbox", "email_inbox", "mail" -> inboxCard(body)
            "review", "confirm" -> reviewCard(body)
            "plan", "plan_for_it", "actions" -> planCard(body)
            "choice", "choose", "options" -> choiceCard(body)
            "checklist", "list" -> checklistCard(body)
            "form" -> formCard(body)

            else -> null
        }
    }

    fun placeList(value: JsonElement?): List<ReplyCard.Place> =
        (value as? JsonArray).orEmpty().mapNotNull(::place).take(maxPlaces)

    fun place(value: JsonElement?): ReplyCard.Place? {
        if (value == null || value is JsonNull) return null
        // Un lieu qui n'est que son nom : « Tram 28 Café ».
        (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return ReplyCard.Place(name = it.take(120))
        }
        val body = value as? JsonObject ?: return null
        val name = text(body["name"] ?: body["title"]) ?: return null
        val latitude = number(body["latitude"] ?: body["lat"])
        val longitude = number(body["longitude"] ?: body["lon"] ?: body["lng"])
        val place = ReplyCard.Place(
            name = name.take(120),
            address = text(body["address"]),
            latitude = latitude,
            longitude = longitude,
            category = text(body["category"]),
            rating = number(body["rating"])?.coerceIn(0.0, 5.0),
            note = text(body["note"] ?: body["description"])?.take(300),
            phone = text(body["phone"]),
            url = text(body["url"] ?: body["website"])
                ?.takeIf { it.startsWith("http", ignoreCase = true) },
            price = placePrice(body["price"] ?: body["price_level"] ?: body["priceLevel"]),
            hours = placeHours(body),
            open = bool(body["open_now"] ?: body["openNow"] ?: body["open"]),
            pick = if (bool(body["pick"] ?: body["best"] ?: body["recommended"]) == true) true else null,
        )
        // Une coordonnée hors du globe est laissée de côté : la carte n'a plus que son nom.
        return if (place.hasCoordinate) place else place.copy(latitude = null, longitude = null)
    }

    /** Un booléen lu avec indulgence : vrai/faux, ou « true »/« false » en texte. */
    fun bool(value: JsonElement?): Boolean? {
        val primitive = value as? JsonPrimitive ?: return null
        if (!primitive.isString) return primitive.contentOrNull?.toBooleanStrictOrNull()
        return when (primitive.contentOrNull?.trim()?.lowercase(Locale.US)) {
            "true", "yes", "1" -> true
            "false", "no", "0" -> false
            else -> null
        }
    }

    /** « $$ » comme donné, ou un niveau de 1 à 4 comme autant de signes dollar. */
    fun placePrice(value: JsonElement?): String? {
        number(value)?.let { level ->
            val whole = Math.round(level).toInt()
            return if (whole in 1..4) "$".repeat(whole) else null
        }
        return text(value)?.takeIf { it.length <= 5 }
    }

    /**
     * Ouvert ou non, en mots : comme l'agent les a écrits, ou faits depuis l'heure de fermeture
     * (« open_until » : « 9 PM », « closes » : « 5 PM »).
     */
    fun placeHours(body: JsonObject): String? {
        text(body["hours"] ?: body["status"] ?: body["opening_hours"])?.let { return it.take(60) }
        (body["open"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { return it.take(60) }
        text(body["open_until"] ?: body["openUntil"])?.let { until ->
            return (if (until.lowercase(Locale.US).startsWith("open")) until else "Open until $until").take(60)
        }
        text(body["closes"] ?: body["closes_at"] ?: body["closesAt"])?.let { closes ->
            return (if (closes.lowercase(Locale.US).startsWith("close")) closes else "Closes at $closes").take(60)
        }
        return null
    }

    fun route(value: JsonElement?): ReplyCard.Route? {
        val body = value as? JsonObject ?: return null
        val to = place(body["to"]) ?: return null
        val mode = ReplyCard.Route.Mode.fromLenient(text(body["mode"]))
        val from = if (text(body["from"])?.lowercase(Locale.US) == "here") null else place(body["from"])
        val via = placeList(body["via"] ?: body["stops"])
        return ReplyCard.Route(from = from, to = to, mode = mode, via = via)
    }

    /** Les tracés d'une carte (`shapes`) : une ligne ou une aire, ses points `[lat, lon]`. */
    fun shapes(value: JsonElement?): List<ReplyCard.MapShape> =
        (value as? JsonArray).orEmpty().mapNotNull(::shape).take(maxShapes)

    fun shape(value: JsonElement?): ReplyCard.MapShape? {
        val body = value as? JsonObject ?: return null
        val kind = when (text(body["kind"])?.lowercase(Locale.US)) {
            "line", "path", "polyline" -> ReplyCard.MapShape.Kind.LINE
            "area", "polygon", "zone" -> ReplyCard.MapShape.Kind.AREA
            else -> return null
        }
        val points = (body["points"] as? JsonArray).orEmpty().mapNotNull { point ->
            val pair = point as? JsonArray ?: return@mapNotNull null
            val lat = number(pair.getOrNull(0)) ?: return@mapNotNull null
            val lon = number(pair.getOrNull(1)) ?: return@mapNotNull null
            if (lat in -90.0..90.0 && lon in -180.0..180.0) listOf(lat, lon) else null
        }
        if (points.size < 2) return null
        return ReplyCard.MapShape(kind = kind, points = points, name = text(body["name"]))
    }

    fun weather(value: JsonObject): ReplyCard.Weather? {
        val place = text(value["place"] ?: value["location"]) ?: return null
        val units = text(value["units"])?.let { if (it.uppercase(Locale.US).startsWith("F")) "F" else "C" }
            ?: preferredUnits()
        var now: ReplyCard.Weather.Now? = null
        // Un relevé nomme sa condition : une température sans condition est un espace réservé (l'agent
        // a déjà envoyé 0 et « » alors que sa réponse disait 85 °F et ciel clair), jamais dessiné.
        val reading = (value["now"] ?: value["current"]) as? JsonObject
        if (reading != null) {
            val temperature = number(reading["temperature"] ?: reading["temp"])
            val condition = text(reading["condition"])
            if (temperature != null && condition != null) {
                now = ReplyCard.Weather.Now(
                    temperature = temperature,
                    condition = ReplyCard.Condition.fromLenient(condition),
                    feelsLike = number(reading["feels_like"] ?: reading["feelsLike"]),
                    high = number(reading["high"]),
                    low = number(reading["low"]),
                    wind = text(reading["wind"]),
                    humidity = number(reading["humidity"])?.let { Math.round(it).toInt() },
                    precipitation = number(reading["precipitation"] ?: reading["chance_of_rain"])
                        ?.let { Math.round(it).toInt() },
                    summary = text(reading["summary"])?.take(200),
                    night = (reading["night"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull(),
                    gusts = number(reading["gusts"] ?: reading["wind_gusts"])?.takeIf { it >= 0 },
                )
            }
        }
        val hours = (value["hours"] as? JsonArray).orEmpty().mapNotNull { element ->
            val hour = element as? JsonObject ?: return@mapNotNull null
            val time = text(hour["time"]) ?: return@mapNotNull null
            val temperature = number(hour["temperature"] ?: hour["temp"]) ?: return@mapNotNull null
            val condition = text(hour["condition"]) ?: return@mapNotNull null
            ReplyCard.Weather.Hour(
                time = time,
                temperature = temperature,
                condition = ReplyCard.Condition.fromLenient(condition),
                precipitation = number(hour["precipitation"])?.let { Math.round(it).toInt() },
                night = (hour["night"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull(),
                gusts = number(hour["gusts"] ?: hour["wind_gusts"])?.takeIf { it >= 0 },
            )
        }.take(24)
        val days = (value["days"] as? JsonArray).orEmpty().mapNotNull { element ->
            val day = element as? JsonObject ?: return@mapNotNull null
            val date = text(day["date"] ?: day["day"]) ?: return@mapNotNull null
            val high = number(day["high"]) ?: return@mapNotNull null
            val low = number(day["low"]) ?: return@mapNotNull null
            val condition = text(day["condition"]) ?: return@mapNotNull null
            ReplyCard.Weather.Day(
                date = date,
                high = high,
                low = low,
                condition = ReplyCard.Condition.fromLenient(condition),
                precipitation = number(day["precipitation"])?.let { Math.round(it).toInt() },
            )
        }.take(10)
        // Exactement 0 et rien d'autre lu avec lui, sur une carte qui n'a rien de plus : un espace
        // réservé lui aussi (l'agent a envoyé 0 et « clear » sans avoir cherché la météo). Un vrai 0
        // vient avec ses autres nombres.
        if (now != null && now.temperature == 0.0 && now.high == null && now.low == null && now.feelsLike == null &&
            now.wind == null && now.humidity == null && now.precipitation == null && now.summary == null &&
            hours.isEmpty() && days.isEmpty()
        ) {
            now = null
        }
        // Ce qui n'a rien pu être lu est gardé tout de même : le lieu suffit à une carte pour être
        // cherchée. Elle n'est dessinée qu'une fois qu'elle a un relevé (`hasReading`).
        return ReplyCard.Weather(
            place = place.take(80),
            units = units,
            now = now,
            hours = hours,
            days = days,
            source = text(value["source"]),
            updated = text(value["updated"])?.take(40),
        )
    }

    /** Une valeur lue comme du texte : une chaîne non vide, ou un nombre écrit comme tel. */
    fun text(value: JsonElement?): String? {
        if (value == null || value is JsonNull) return null
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive.isString) {
            val text = primitive.contentOrNull?.trim().orEmpty()
            return text.takeIf { it.isNotEmpty() }
        }
        val number = primitive.doubleOrNull ?: return null
        return if (number == Math.floor(number) && !number.isInfinite()) {
            number.toLong().toString()
        } else {
            number.toString()
        }
    }

    /** Un nombre, lu même écrit « 61°F » ou « 55% ». */
    fun number(value: JsonElement?): Double? {
        if (value == null || value is JsonNull) return null
        val primitive = value as? JsonPrimitive ?: return null
        primitive.doubleOrNull?.let { if (it.isFinite()) return it }
        val text = primitive.contentOrNull ?: return null
        val cleaned = text.replace("°", "").replace("%", "").trim { it.isLetter() || it.isWhitespace() }
        return cleaned.toDoubleOrNull()
    }
}
