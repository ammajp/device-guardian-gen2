package com.guardian.devicecontrol.ui

/**
 * WorldCitiesData provides an extensive dictionary of 700+ major world cities across
 * all continents (Asia, Europe, Africa, North America, South America, Oceania, Middle East).
 */
object WorldCitiesData {
    val CITIES: Set<String> by lazy {
        hashSetOf(
            // Asia & Middle East
            "tokyo", "yokohama", "osaka", "nagoya", "sapporo", "fukuoka", "kobe", "kyoto", "sendai", "hiroshima",
            "beijing", "shanghai", "guangzhou", "shenzhen", "tianjin", "wuhan", "dongguan", "chengdu", "nanjing", "chongqing",
            "hangzhou", "xi'an", "shenyang", "harbin", "suzhou", "jinan", "zhengzhou", "dalian", "kunming", "qingdao",
            "mumbai", "delhi", "bangalore", "hyderabad", "ahmedabad", "chennai", "kolkata", "surat", "pune", "jaipur",
            "lucknow", "kanpur", "nagpur", "indore", "thane", "bhopal", "patna", "vadodara", "ghaziabad", "ludhiana",
            "dhaka", "chittagong", "khulna", "rajshahi", "sylhet", "barisal", "rangpur", "comilla", "mymensingh", "gazipur",
            "karachi", "lahore", "faisalabad", "rawalpindi", "gujranwala", "peshawar", "multan", "islamabad", "quetta", "sialkot",
            "jakarta", "surabaya", "bandung", "medan", "bekasi", "semarang", "tangerang", "depok", "palembang", "makassar",
            "manila", "quezon city", "davao", "caloocan", "cebu", "zamboanga", "taguig", "pasig", "valenzuela", "paranaque",
            "bangkok", "nonthaburi", "nakhon ratchasima", "chiang mai", "hat yai", "udon thani", "pattaya", "phuket",
            "hanoi", "ho chi minh city", "da nang", "hai phong", "can tho", "bien hoa", "nha trang", "hue",
            "kuala lumpur", "george town", "johor bahru", "ipoh", "kuching", "kota kinabalu", "shah alam", "malacca",
            "singapore", "seoul", "busan", "incheon", "daegu", "daejeon", "gwangju", "suwon", "ulsan", "changwon",
            "taipei", "kaohsiung", "taichung", "tainan", "taoyuan", "hsinchu",
            "tehran", "mashhad", "isfahan", "karaj", "shiraz", "tabriz", "qom", "ahvaz", "kermanshah", "urmia",
            "baghdad", "basra", "mosul", "erbil", "kirkuk", "najaf", "sulaymaniyah", "karbala",
            "riyadh", "jeddah", "mecca", "medina", "dammam", "khobar", "tabuk", "buraidah", "taif",
            "dubai", "abu dhabi", "sharjah", "al ain", "ajman", "ras al khaimah", "fujairah",
            "doha", "al wakrah", "al khor", "kuwait city", "al ahmadi", "hawalli", "manama", "riffa", "muharraq",
            "muscat", "salalah", "sohar", "sanaa", "aden", "taiz", "al hudaydah",
            "amman", "zarqa", "irbid", "beirut", "tripoli", "sidon", "damascus", "aleppo", "homs", "latakia",
            "jerusalem", "tel aviv", "haifa", "rishon lezion", "petah tikva", "ashdod", "netanya", "beer sheva",
            "tashkent", "samarkand", "bukhara", "almaty", "astana", "shymkent", "bishkek", "dushanbe", "ashgabat",
            "baku", "yerevan", "tbilisi", "batumi", "ulaanbaatar", "kathmandu", "pokhara", "colombo", "kandy", "galle",
            "thimphu", "male", "kabul", "kandahar", "herat", "mazar-i-sharif",

            // Europe
            "london", "birmingham", "glasgow", "manchester", "liverpool", "leeds", "sheffield", "edinburgh", "bristol", "belfast",
            "paris", "marseille", "lyon", "toulouse", "nice", "nantes", "strasbourg", "montpellier", "bordeaux", "lille",
            "berlin", "hamburg", "munich", "cologne", "frankfurt", "stuttgart", "dusseldorf", "dortmund", "essen", "leipzig",
            "madrid", "barcelona", "valencia", "seville", "zaragoza", "malaga", "murcia", "palma", "las palmas", "bilbao",
            "rome", "milan", "naples", "turin", "palermo", "genoa", "bologna", "florence", "bari", "catania", "venice", "verona",
            "moscow", "saint petersburg", "novosibirsk", "yekaterinburg", "kazan", "nizhny novgorod", "chelyabinsk", "samara", "omsk", "rostov-on-don",
            "kiev", "kharkiv", "odessa", "dnipro", "donetsk", "zaporizhzhia", "lviv", "kryvyi rih",
            "warsaw", "krakow", "lodz", "wroclaw", "poznan", "gdansk", "szczecin", "bydgoszcz", "lublin", "katowice",
            "amsterdam", "rotterdam", "the hague", "utrecht", "eindhoven", "tilburg", "groningen", "almere", "breda", "nijmegen",
            "brussels", "antwerp", "ghent", "charleroi", "liege", "bruges", "namur", "leuven",
            "vienna", "graz", "linz", "salzburg", "innsbruck", "klagenfurt",
            "zurich", "geneva", "basel", "lausanne", "bern", "winterthur", "lucerne", "st. gallen",
            "stockholm", "gothenburg", "malmo", "uppsala", "vasteras", "orebro",
            "oslo", "bergen", "trondheim", "stavanger", "drammen",
            "copenhagen", "aarhus", "odense", "aalborg", "frederiksberg",
            "helsinki", "espoo", "tampere", "vantaa", "oulu", "turku",
            "dublin", "cork", "limerick", "galway", "waterford",
            "lisbon", "porto", "vila nova de gaia", "amadora", "braga", "funchal", "coimbra",
            "athens", "thessaloniki", "patras", "heraklion", "larissa", "volos",
            "prague", "brno", "ostrava", "plzen", "liberec", "olomouc",
            "budapest", "debrecen", "szeged", "miskolc", "pecs", "gyor",
            "bucharest", "cluj-napoca", "timisoara", "iasi", "constanta", "craiova", "brasov",
            "sofia", "plovdiv", "varna", "burgas", "ruse",
            "belgrade", "novi sad", "nis", "kragujevac", "zagreb", "split", "rijeka", "osijek",
            "sarajevo", "banja luka", "tuzla", "zenica", "skopje", "bitola", "kumanovo",
            "tirana", "durres", "vlora", "shkoder", "pristina", "prizren", "podgorica",
            "bratislava", "kosice", "presov", "zilina", "ljubljana", "maribor", "kranj",
            "tallinn", "tartu", "riga", "daugavpils", "vilnius", "kaunas", "klaipeda",
            "minsk", "gomel", "mogilev", "vitebsk", "grodno", "brest",
            "reykjavik", "valletta", "luxembourg", "monaco", "andorra la vella", "san marino",

            // North America
            "new york", "los angeles", "chicago", "houston", "phoenix", "philadelphia", "san antonio", "san diego", "dallas", "san jose",
            "austin", "jacksonville", "fort worth", "columbus", "charlotte", "san francisco", "indianapolis", "seattle", "denver", "washington",
            "boston", "el paso", "nashville", "detroit", "oklahoma city", "portland", "las vegas", "memphis", "louisville", "baltimore",
            "milwaukee", "albuquerque", "tucson", "fresno", "sacramento", "kansas city", "mesa", "atlanta", "omaha", "colorado springs",
            "raleigh", "long beach", "virginia beach", "miami", "oakland", "minneapolis", "tulsa", "bakersfield", "tampa", "wichita",
            "toronto", "montreal", "vancouver", "calgary", "edmonton", "ottawa", "winnipeg", "quebec city", "hamilton", "kitchener",
            "halifax", "victoria", "windsor", "saskatoon", "regina", "st. john's", "kelowna",
            "mexico city", "tijuana", "ecatepec", "leon", "puebla", "ciudad juarez", "guadalajara", "zapopan", "monterrey", "nezahualcoyotl",
            "chihuahua", "merida", "cancun", "saltillo", "aguascalientes", "hermosillo", "san luis potosi", "culiacan", "queretaro", "morelia",
            "havana", "santiago de cuba", "camaguey", "holguin", "guantanamo",
            "santo domingo", "santiago de los caballeros", "port-au-prince", "kingston", "montego bay",
            "guatemala city", "mixco", "villa nueva", "san salvador", "soyapango", "santa ana",
            "tegucigalpa", "san pedro sula", "managua", "leon nicaragua", "san jose costa rica", "panama city",

            // South America
            "sao paulo", "rio de janeiro", "brasilia", "salvador", "fortaleza", "belo horizonte", "manaus", "curitiba", "recife", "porto alegre",
            "goiania", "belem", "guarulhos", "campinas", "sao luis", "sao goncalo", "maceio", "duque de caxias", "natal", "teresina",
            "buenos aires", "cordoba", "rosario", "mendoza", "san miguel de tucuman", "la plata", "mar del plata", "salta", "santa fe", "san juan",
            "bogota", "medellin", "cali", "barranquilla", "cartagena", "cucuta", "soledad", "ibague", "bucaramanga", "santa marta",
            "lima", "arequipa", "trujillo", "chiclayo", "piura", "iquitos", "cusco", "chimbote", "huancayo", "tacna",
            "santiago", "puente alto", "antofagasta", "vina del mar", "valparaiso", "talcahuano", "san bernardo", "temuco", "iquique", "concepcion",
            "caracas", "maracaibo", "valencia venezuela", "barquisimeto", "ciudad guayana", "maturin", "maracay", "barcelona venezuela",
            "quito", "guayaquil", "cuenca", "santo domingo ecuador", "machala", "durán", "manta", "portoviejo",
            "la paz", "santa cruz de la sierra", "el alto", "cochabamba", "oruro", "sucre", "tarija", "potosi",
            "montevideo", "salto", "ciudad de la costa", "paysandu", "asuncion", "ciudad del este", "san lorenzo", "luque",
            "georgetown", "paramaribo", "cayenne",

            // Africa
            "cairo", "alexandria", "giza", "shubra el kheima", "port said", "suez", "luxor", "aswan", "mansoura", "tanta",
            "lagos", "kano", "ibadan", "benin city", "port harcourt", "jos", "ilorin", "abuja", "kaduna", "enugu",
            "johannesburg", "cape town", "durban", "pretoria", "port elizabeth", "bloemfontein", "east london", "nelspruit", "polokwane", "kimberley",
            "kinshasa", "lubumbashi", "mbuji-mayi", "kananga", "kisangani", "bukavu", "goma", "likasi",
            "nairobi", "mombasa", "kisumu", "nakuru", "eldoret", "ruiru", "malindi", "naivasha",
            "addis ababa", "dire dawa", "mekelle", "gondar", "bahir dar", "hawassa", "jimma",
            "casablanca", "rabat", "fes", "marrakech", "tangier", "agadir", "meknes", "oujda", "kenitra", "tetouan",
            "algiers", "oran", "constantine", "annaba", "blida", "batna", "djelfa", "setif", "sidi bel abbes",
            "tunis", "sfax", "sousse", "ettadhamen", "kairouan", "bizerte", "gabes",
            "accra", "kumasi", "tamale", "sekondi-takoradi", "ashaiman", "sunyani", "cape coast",
            "abidjan", "bouake", "daloa", "yamoussoukro", "san-pedro", "korhogo",
            "dakar", "touba", "thies", "kaolack", "mbour", "saint-louis",
            "luanda", "huambo", "lobito", "benguela", "lubango", "malanje",
            "dar es salaam", "mwanza", "arusha", "dodoma", "mbeya", "morogoro", "tanga", "zanzibar city",
            "kampala", "nansana", "kira", "mbarara", "mukono", "gulu", "jinja",
            "kigali", "butare", "gitarama", "ruhengeri", "gisenyi",
            "lusaka", "kitwe", "ndola", "kabwe", "chingola", "mufulira",
            "harare", "bulawayo", "chitungwiza", "mutare", "epworth", "gweru", "kwekwe",
            "maputo", "matola", "beira", "nampula", "chimoio", "nacala",
            "antananarivo", "toamasina", "antsirabe", "mahajanga", "fianarantsoa",
            "khartoum", "omdurman", "khartoum north", "nyala", "port sudan", "kassala", "el obeid",
            "tripoli libya", "benghazi", "misrata", "tarhuna", "al khums", "zawiya",
            "nouakchott", "nouadhibou", "bamako", "sikasso", "mopti", "ouagadougou", "bobo-dioulasso",
            "niamey", "zinder", "maradi", "n'djamena", "moundou", "sarh",
            "lome", "sokode", "cotonou", "porto-novo", "parakou", "djougou",
            "libreville", "port-gentil", "franceville", "brazzaville", "pointe-noire",
            "monrovia", "freetown", "conakry", "bissau", "banjul", "windhoek", "gaborone", "maseru", "mbabane",

            // Oceania
            "sydney", "melbourne", "brisbane", "perth", "adelaide", "gold coast", "canberra", "newcastle", "wollongong", "hobart",
            "geelong", "townsville", "cairns", "darwin", "toowoomba", "ballarat", "bendigo", "albury", "launceston", "mackay",
            "auckland", "wellington", "christchurch", "hamilton nz", "tauranga", "napier-hastings", "dunedin", "palmerston north",
            "suva", "lautoka", "nadi", "port moresby", "lae", "honiara", "port vila", "apia", "nuku'alofa"
        )
    }

    /**
     * Checks whether an entered city string matches a valid world city.
     */
    fun isValidCity(cityName: String): Boolean {
        val clean = cityName.trim().lowercase()
        if (clean.length < 2) return false
        return CITIES.contains(clean)
    }
}
