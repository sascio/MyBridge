package com.nuvio.app.features.livetv.sports

/**
 * The Sports page's league catalogue, ported from the reference `sports/SportsCatalog.kt`.
 *
 * The league data itself is the reference's, unchanged: 113 competitions with their ESPN feed
 * paths, the words guides use to name them, the regions they are suggested in, and their usual
 * lengths. Re-typing this by hand would introduce drift, so it is transcribed directly.
 */
object LiveTvSportsCatalog {

    public const val SHARED_DATA_ENABLED: Boolean = true

    private val US = setOf("US")
    private val UK = setOf("UK", "IE")
    private val NA = setOf("US", "CA")
    private val EVERYWHERE = League.ALL_REGIONS

    val leagues: List<League> = listOf(
        // ---- American football
        // NFL and NBA: on by default in the US and Canada only (elsewhere, add them in Leagues or follow a team).
        League("football/nfl", Sport.AMERICAN_FOOTBALL, "NFL", "NFL", "football/nfl", guideWords = listOf("NFL"),
            regions = NA, minutes = 195, color = 0xFF013369),
        League("football/college-football", Sport.AMERICAN_FOOTBALL, "College Football", "NCAAF", "football/college-football",
            guideWords = listOf("College Football", "NCAA Football", "NCAAF", "CFB"), regions = NA, minutes = 210,
            schoolNames = true, espnQuery = "&groups=80", color = 0xFF1E3A5F),
        // ---- Basketball
        League("basketball/nba", Sport.BASKETBALL, "NBA", "NBA", "basketball/nba", guideWords = listOf("NBA"),
            regions = NA, minutes = 150, color = 0xFF1D428A),
        League("basketball/wnba", Sport.BASKETBALL, "WNBA", "WNBA", "basketball/wnba", guideWords = listOf("WNBA"),
            regions = NA, minutes = 120, color = 0xFFC8102E),
        League("basketball/mens-college-basketball", Sport.BASKETBALL, "Men's College Basketball", "NCAAM",
            "basketball/mens-college-basketball", guideWords = listOf("College Basketball", "NCAA Basketball", "NCAAM"),
            regions = US, minutes = 125, schoolNames = true, espnQuery = "&groups=50", color = 0xFF2B4C7E),
        League("basketball/womens-college-basketball", Sport.BASKETBALL, "Women's College Basketball", "NCAAW",
            "basketball/womens-college-basketball", guideWords = listOf("Women's College Basketball", "NCAAW"),
            regions = US, minutes = 125, schoolNames = true, espnQuery = "&groups=50", color = 0xFF5B3A8C),
        // ---- Hockey and baseball
        League("hockey/nhl", Sport.HOCKEY, "NHL", "NHL", "hockey/nhl", guideWords = listOf("NHL"),
            regions = setOf("US", "CA", "OTHER"), minutes = 160, color = 0xFF111111),
        League("baseball/mlb", Sport.BASEBALL, "MLB", "MLB", "baseball/mlb", guideWords = listOf("MLB", "Baseball"),
            regions = setOf("US", "CA", "OTHER"), minutes = 185, color = 0xFF002D72),
        // ---- Football (soccer)
        League("soccer/eng.1", Sport.FOOTBALL, "Premier League", "EPL", "soccer/eng.1", guideWords = listOf("Premier League", "EPL"),
            regions = EVERYWHERE, minutes = 115, color = 0xFF3D195B),
        League("soccer/eng.2", Sport.FOOTBALL, "Championship", "EFL", "soccer/eng.2", guideWords = listOf("Championship", "EFL"),
            regions = UK, minutes = 115, color = 0xFF1C2C5B),
        League("soccer/eng.3", Sport.FOOTBALL, "League One", "L1", "soccer/eng.3", guideWords = listOf("League One", "EFL"),
            regions = UK, minutes = 115, color = 0xFF1C2C5B),
        League("soccer/eng.4", Sport.FOOTBALL, "League Two", "L2", "soccer/eng.4", guideWords = listOf("League Two", "EFL"),
            regions = UK, minutes = 115, color = 0xFF1C2C5B),
        League("soccer/eng.fa", Sport.FOOTBALL, "FA Cup", "FA CUP", "soccer/eng.fa", guideWords = listOf("FA Cup"),
            regions = UK, minutes = 125, color = 0xFF7A0019),
        League("soccer/eng.league_cup", Sport.FOOTBALL, "Carabao Cup", "EFL CUP", "soccer/eng.league_cup",
            guideWords = listOf("Carabao Cup", "EFL Cup", "League Cup"), regions = UK, minutes = 125, color = 0xFF00563F),
        League("soccer/sco.1", Sport.FOOTBALL, "Scottish Premiership", "SPFL", "soccer/sco.1",
            guideWords = listOf("Scottish Premiership", "SPFL"), regions = UK, minutes = 115, color = 0xFF2B2D7A),
        League("soccer/eng.w.1", Sport.FOOTBALL, "Women's Super League", "WSL", "soccer/eng.w.1",
            guideWords = listOf("Women's Super League", "WSL"), regions = UK, minutes = 115, color = 0xFF2C1E5A),
        League("soccer/uefa.champions", Sport.FOOTBALL, "Champions League", "UCL", "soccer/uefa.champions",
            guideWords = listOf("Champions League", "UCL"), regions = EVERYWHERE, minutes = 120, color = 0xFF0B1E5B),
        League("soccer/uefa.europa", Sport.FOOTBALL, "Europa League", "UEL", "soccer/uefa.europa",
            guideWords = listOf("Europa League", "UEL"), regions = setOf("UK", "IE", "US", "OTHER"), minutes = 120, color = 0xFFF26522),
        League("soccer/uefa.europa.conf", Sport.FOOTBALL, "Conference League", "UECL", "soccer/uefa.europa.conf",
            guideWords = listOf("Conference League", "UECL"), regions = UK, minutes = 120, color = 0xFF00A859),
        League("soccer/esp.1", Sport.FOOTBALL, "LaLiga", "LALIGA", "soccer/esp.1", guideWords = listOf("LaLiga", "La Liga"),
            regions = EVERYWHERE, minutes = 115, color = 0xFFEE3524),
        League("soccer/ita.1", Sport.FOOTBALL, "Serie A", "SERIE A", "soccer/ita.1", guideWords = listOf("Serie A"),
            regions = setOf("UK", "IE", "US", "AU", "OTHER"), minutes = 115, color = 0xFF024494),
        League("soccer/ger.1", Sport.FOOTBALL, "Bundesliga", "BUNDES", "soccer/ger.1", guideWords = listOf("Bundesliga"),
            regions = setOf("UK", "IE", "US", "AU", "OTHER"), minutes = 115, color = 0xFFD20515),
        League("soccer/fra.1", Sport.FOOTBALL, "Ligue 1", "LIGUE 1", "soccer/fra.1", guideWords = listOf("Ligue 1"),
            regions = setOf("UK", "IE", "OTHER"), minutes = 115, color = 0xFF091C3E),
        League("soccer/usa.1", Sport.FOOTBALL, "MLS", "MLS", "soccer/usa.1", guideWords = listOf("MLS"),
            regions = NA, minutes = 115, color = 0xFF001F5B),
        League("soccer/usa.nwsl", Sport.FOOTBALL, "NWSL", "NWSL", "soccer/usa.nwsl", guideWords = listOf("NWSL"),
            regions = US, minutes = 115, color = 0xFF0A2240),
        League("soccer/mex.1", Sport.FOOTBALL, "Liga MX", "LIGA MX", "soccer/mex.1", guideWords = listOf("Liga MX"),
            regions = US, minutes = 115, color = 0xFF1A7F3C),
        // ---- International (national teams: following one covers all of these)
        League("soccer/fifa.world", Sport.FOOTBALL, "World Cup", "WORLD CUP", "soccer/fifa.world",
            guideWords = listOf("World Cup", "FIFA World Cup"), regions = EVERYWHERE, minutes = 120, color = 0xFF56042C, national = true),
        League("soccer/uefa.euro", Sport.FOOTBALL, "European Championship", "EURO", "soccer/uefa.euro",
            guideWords = listOf("European Championship", "UEFA Euro"), regions = setOf("UK", "IE", "OTHER"), minutes = 120, color = 0xFF143CDB, national = true),
        League("soccer/uefa.nations", Sport.FOOTBALL, "Nations League", "UNL", "soccer/uefa.nations",
            guideWords = listOf("Nations League"), regions = setOf("UK", "IE", "OTHER"), minutes = 120, color = 0xFF0E1B4D, national = true),
        League("soccer/fifa.worldq.uefa", Sport.FOOTBALL, "World Cup Qualifying (Europe)", "WCQ", "soccer/fifa.worldq.uefa",
            guideWords = listOf("World Cup Qualifier", "World Cup Qualifying"), regions = setOf("UK", "IE", "OTHER"), minutes = 120, color = 0xFF56042C, national = true),
        League("soccer/uefa.euroq", Sport.FOOTBALL, "Euro Qualifying", "EURO Q", "soccer/uefa.euroq",
            guideWords = listOf("Euro Qualifier", "European Qualifier"), regions = setOf("UK", "IE", "OTHER"), minutes = 120, color = 0xFF143CDB, national = true),
        League("soccer/fifa.friendly", Sport.FOOTBALL, "International Friendlies", "FRIENDLY", "soccer/fifa.friendly",
            guideWords = listOf("International Friendly"), regions = emptySet(), minutes = 120, color = 0xFF33415C, national = true),
        League("soccer/fifa.worldq.concacaf", Sport.FOOTBALL, "World Cup Qualifying (CONCACAF)", "WCQ", "soccer/fifa.worldq.concacaf",
            guideWords = listOf("World Cup Qualifier", "World Cup Qualifying"), regions = NA, minutes = 120, color = 0xFF56042C, national = true),
        League("soccer/concacaf.nations.league", Sport.FOOTBALL, "CONCACAF Nations League", "CNL", "soccer/concacaf.nations.league",
            guideWords = listOf("Nations League"), regions = NA, minutes = 120, color = 0xFF002F6C, national = true),
        League("soccer/concacaf.gold", Sport.FOOTBALL, "Gold Cup", "GOLD CUP", "soccer/concacaf.gold",
            guideWords = listOf("Gold Cup"), regions = NA, minutes = 120, color = 0xFFB8860B, national = true),
        League("soccer/conmebol.america", Sport.FOOTBALL, "Copa América", "COPA", "soccer/conmebol.america",
            guideWords = listOf("Copa America"), regions = setOf("US", "OTHER"), minutes = 120, color = 0xFF003DA5, national = true),
        // ---- Rugby union internationals (ESPN; national teams: following England covers all of these)
        League("rugby/180659", Sport.RUGBY, "Six Nations", "6N", "rugby/180659",
            guideWords = listOf("Six Nations", "6 Nations"), regions = setOf("UK", "IE", "OTHER"), minutes = 110, color = 0xFF0A2463, national = true),
        League("rugby/289234", Sport.RUGBY, "Rugby Test Matches", "TESTS", "rugby/289234",
            guideWords = listOf("Summer Tour", "Rugby Union", "Test Match", "Lions Tour"),
            regions = setOf("UK", "IE", "AU", "OTHER"), minutes = 110, color = 0xFF1B4332, national = true),
        League("rugby/244293", Sport.RUGBY, "The Rugby Championship", "TRC", "rugby/244293",
            guideWords = listOf("Rugby Championship"), regions = setOf("AU", "OTHER"), minutes = 110, color = 0xFF002B5C, national = true),
        League("rugby/164205", Sport.RUGBY, "Rugby World Cup", "RWC", "rugby/164205",
            guideWords = listOf("Rugby World Cup"), regions = setOf("UK", "IE", "AU", "US", "OTHER"), minutes = 110, color = 0xFF0B4F2E, national = true),
        League("rugby/17567", Sport.RUGBY, "Nations Championship", "NATIONS", "rugby/17567",
            guideWords = listOf("Nations Championship", "Autumn Nations", "Autumn Internationals"), regions = setOf("UK", "IE", "AU", "OTHER"), minutes = 110, color = 0xFF14213D, national = true),
        rug("289237", "Women's Rugby World Cup", "WRWC", listOf("Women's Rugby World Cup"), color = 0xFF6A1B4D, women = true, national = true),
        // ---- Rugby union clubs
        rug("267979", "Premiership Rugby", "PREM", listOf("Premiership Rugby", "Gallagher Prem", "Gallagher Premiership"), setOf("UK", "IE"), 0xFF00205B),
        rug("270557", "United Rugby Championship", "URC", listOf("United Rugby Championship", "URC"), setOf("UK", "IE"), 0xFF0E2A47),
        rug("271937", "Champions Cup", "EPCR", listOf("Champions Cup", "Investec Champions Cup"), setOf("UK", "IE", "OTHER"), 0xFF0A1F44),
        rug("272073", "Challenge Cup", "CHALL", listOf("Challenge Cup", "EPCR Challenge Cup"), color = 0xFF2E4057),
        rug("270559", "Top 14", "TOP 14", listOf("Top 14"), setOf("OTHER"), 0xFF003F87),
        rug("242041", "Super Rugby Pacific", "SUPER", listOf("Super Rugby"), setOf("AU"), 0xFF00395D),
        rug("270563", "NPC (New Zealand)", "NPC", listOf("NPC", "Bunnings NPC", "Mitre 10 Cup"), setOf("AU"), 0xFF111111),
        rug("270555", "Currie Cup", "CURRIE", listOf("Currie Cup"), color = 0xFF006400),
        rug("289262", "Major League Rugby", "MLR", listOf("Major League Rugby", "MLR"), setOf("US"), 0xFF0B2545),
        // ---- Rugby league
        League("rugby-league/3", Sport.RUGBY, "NRL", "NRL", "rugby-league/3", guideWords = listOf("NRL", "National Rugby League", "NRL Premiership"),
            regions = setOf("AU"), minutes = 110, color = 0xFF1E2A5E),
        // ---- Cricket (live scores from ESPN; the guide's "Cricket" still finds the rest)
        League("cricket/8048", Sport.CRICKET, "Indian Premier League", "IPL", "cricket/8048", guideWords = listOf("IPL", "Indian Premier League"),
            regions = setOf("UK", "IE", "AU", "OTHER"), minutes = 230, color = 0xFF19398A),
        League("cricket/8044", Sport.CRICKET, "Big Bash League", "BBL", "cricket/8044", guideWords = listOf("Big Bash", "BBL", "KFC BBL"),
            regions = setOf("AU"), minutes = 200, color = 0xFF00A3E0),
        League("cricket/21275", Sport.CRICKET, "SA20", "SA20", "cricket/21275", guideWords = listOf("SA20", "Betway SA20"),
            regions = emptySet(), minutes = 220, color = 0xFF003B71),
        League("cricket/21266", Sport.CRICKET, "Major League Cricket", "MLC", "cricket/21266", guideWords = listOf("Major League Cricket", "MLC"),
            regions = US, minutes = 220, color = 0xFF0A2240),
        League("cricket/panel", Sport.CRICKET, "International Cricket", "INTL", "cricket/panel",
            guideWords = listOf("Test Match", "ODI", "One Day International", "T20 International", "The Ashes"),
            regions = setOf("UK", "IE", "AU", "OTHER"), minutes = 480, color = 0xFF0E5A3A),
        // ---- Aussie rules
        League("australian-football/afl", Sport.AUSSIE_RULES, "AFL", "AFL", "australian-football/afl", guideWords = listOf("AFL", "Aussie Rules"),
            regions = setOf("AU"), minutes = 150, color = 0xFF01285E),
        // ---- More football (soccer): followable everywhere, in All Events where they're watched
        soc("eng.5", "National League", "NL", listOf("National League", "Vanarama National League"), UK, 0xFF2C3E50),
        soc("eng.trophy", "EFL Trophy", "EFL TR", listOf("EFL Trophy", "Vertu Trophy"), color = 0xFF1C2C5B),
        soc("eng.w.fa", "Women's FA Cup", "WFA", listOf("Women's FA Cup"), color = 0xFF7A0019),
        soc("eng.w.league_cup", "Women's League Cup", "WLC", listOf("Women's League Cup", "Subway Cup"), color = 0xFF2C1E5A),
        soc("sco.2", "Scottish Championship", "SCO 2", listOf("Scottish Championship"), color = 0xFF2B2D7A),
        soc("sco.tennents", "Scottish Cup", "SCO CUP", listOf("Scottish Cup"), UK, 0xFF1F3A93),
        soc("sco.cis", "Scottish League Cup", "SCO LC", listOf("Scottish League Cup", "Premier Sports Cup"), UK, 0xFF2B2D7A),
        soc("uefa.wchampions", "Women's Champions League", "UWCL", listOf("Women's Champions League", "UWCL"), setOf("UK", "IE", "US"), 0xFF0B1E5B),
        soc("esp.2", "LaLiga 2", "LALIGA2", listOf("LaLiga 2", "LaLiga Hypermotion", "Segunda"), color = 0xFFEE3524),
        soc("ita.2", "Serie B", "SERIE B", listOf("Serie B"), color = 0xFF024494),
        soc("ger.2", "2. Bundesliga", "BUNDES2", listOf("2. Bundesliga", "Bundesliga 2"), color = 0xFFD20515),
        soc("fra.2", "Ligue 2", "LIGUE 2", listOf("Ligue 2"), color = 0xFF091C3E),
        soc("ned.1", "Eredivisie", "ERE", listOf("Eredivisie"), setOf("OTHER"), 0xFFE4002B),
        soc("por.1", "Primeira Liga", "POR", listOf("Primeira Liga", "Liga Portugal"), setOf("OTHER"), 0xFF003D7C),
        soc("bel.1", "Belgian Pro League", "BEL", listOf("Pro League", "Jupiler Pro League"), color = 0xFF1A1A1A),
        soc("tur.1", "Süper Lig", "TUR", listOf("Super Lig", "Süper Lig"), color = 0xFFE30A17),
        soc("gre.1", "Greek Super League", "GRE", listOf("Greek Super League"), color = 0xFF0D5EAF),
        soc("aut.1", "Austrian Bundesliga", "AUT", listOf("Austrian Bundesliga"), color = 0xFFED2939),
        soc("den.1", "Danish Superliga", "DEN", listOf("Superliga"), color = 0xFFC8102E),
        soc("swe.1", "Allsvenskan", "SWE", listOf("Allsvenskan"), color = 0xFF005293),
        soc("nor.1", "Eliteserien", "NOR", listOf("Eliteserien"), color = 0xFFBA0C2F),
        soc("rus.1", "Russian Premier League", "RUS", listOf("Russian Premier League"), color = 0xFF2B2D7A),
        soc("ksa.1", "Saudi Pro League", "SPL", listOf("Saudi Pro League", "Roshn Saudi League"), color = 0xFF006C35),
        soc("esp.copa_del_rey", "Copa del Rey", "CDR", listOf("Copa del Rey"), color = 0xFFAA151B),
        soc("ger.dfb_pokal", "DFB-Pokal", "POKAL", listOf("DFB-Pokal", "DFB Pokal", "German Cup"), color = 0xFF1A1A1A),
        soc("ita.coppa_italia", "Coppa Italia", "COPPA", listOf("Coppa Italia"), color = 0xFF009246),
        soc("fra.coupe_de_france", "Coupe de France", "CDF", listOf("Coupe de France"), color = 0xFF002395),
        soc("ned.cup", "KNVB Cup", "KNVB", listOf("KNVB Cup", "KNVB Beker"), color = 0xFFE4002B),
        soc("por.taca.portugal", "Taça de Portugal", "TACA", listOf("Taca de Portugal", "Taça de Portugal"), color = 0xFF003D7C),
        soc("uefa.super_cup", "UEFA Super Cup", "SUPER C", listOf("UEFA Super Cup", "Super Cup"), color = 0xFF0B1E5B),
        soc("eng.charity", "Community Shield", "SHIELD", listOf("Community Shield"), color = 0xFF7A0019),
        soc("fifa.cwc", "Club World Cup", "CWC", listOf("Club World Cup"), color = 0xFF56042C),
        soc("bra.1", "Brasileirão", "BRA", listOf("Brasileirao", "Brasileirão", "Serie A Brazil"), setOf("OTHER"), 0xFF009C3B),
        soc("arg.1", "Liga Profesional (Argentina)", "ARG", listOf("Liga Profesional", "Argentine"), setOf("OTHER"), 0xFF75AADB),
        soc("col.1", "Colombian Primera A", "COL", listOf("Primera A", "Liga BetPlay"), color = 0xFFFCD116),
        soc("chi.1", "Chilean Primera", "CHI", listOf("Chilean Primera"), color = 0xFFD52B1E),
        soc("conmebol.libertadores", "Copa Libertadores", "LIBERT", listOf("Copa Libertadores", "Libertadores"), setOf("US", "OTHER"), 0xFF1D1D1B),
        soc("conmebol.sudamericana", "Copa Sudamericana", "SUDAM", listOf("Copa Sudamericana", "Sudamericana"), color = 0xFF1D3C8F),
        soc("usa.usl.1", "USL Championship", "USL", listOf("USL Championship", "USL"), setOf("US"), 0xFF002F6C),
        soc("usa.usl.l1", "USL League One", "USL1", listOf("USL League One"), color = 0xFF002F6C),
        soc("usa.w.usl.1", "USL Super League", "USLS", listOf("USL Super League"), color = 0xFF5B2C6F),
        soc("usa.open", "U.S. Open Cup", "USOC", listOf("U.S. Open Cup", "US Open Cup"), setOf("US"), 0xFFB22234),
        soc("concacaf.champions", "CONCACAF Champions Cup", "CCC", listOf("Champions Cup", "Concacaf Champions"), setOf("US"), 0xFF002F6C),
        soc("concacaf.leagues.cup", "Leagues Cup", "LGS CUP", listOf("Leagues Cup"), setOf("US"), 0xFF001F5B),
        soc("mex.w.1", "Liga MX Femenil", "MX FEM", listOf("Liga MX Femenil"), color = 0xFF1A7F3C),
        soc("jpn.1", "J1 League", "J1", listOf("J1 League", "J.League"), color = 0xFFC8102E),
        soc("chn.1", "Chinese Super League", "CSL", listOf("Chinese Super League"), color = 0xFFDE2910),
        soc("ind.1", "Indian Super League", "ISL", listOf("Indian Super League", "ISL"), color = 0xFFFF9933),
        soc("aus.1", "A-League Men", "ALM", listOf("A-League"), setOf("AU"), 0xFF0E2D5A),
        soc("aus.w.1", "A-League Women", "ALW", listOf("A-League Women"), setOf("AU"), 0xFF0E2D5A),
        soc("afc.champions", "AFC Champions League Elite", "ACL", listOf("AFC Champions League"), color = 0xFF003876),
        soc("caf.champions", "CAF Champions League", "CAF CL", listOf("CAF Champions League"), color = 0xFF006233),
        soc("rsa.1", "South African Premiership", "PSL", listOf("Betway Premiership", "South African Premiership"), color = 0xFF007A4D),
        // Women's internationals: their own countries list (the Lionesses, the USWNT…)
        soc("fifa.wwc", "Women's World Cup", "WWC", listOf("Women's World Cup"), color = 0xFF56042C, women = true, national = true),
        soc("uefa.weuro", "Women's Euro", "WEURO", listOf("Women's Euro", "Women's European Championship"), color = 0xFF143CDB, women = true, national = true),
        soc("uefa.w.nations", "Women's Nations League", "WUNL", listOf("Women's Nations League"), color = 0xFF0E1B4D, women = true, national = true),
        soc("fifa.friendly.w", "Women's International Friendlies", "W FRIEND", listOf("Women's International", "Women's Friendly"), color = 0xFF33415C, women = true, national = true),
        // More from ESPN: Brazil's state leagues, the other World Cup qualifiers and continental
        // cups, US college soccer. (Ireland, Northern Ireland, Wales, Scottish League One and Two
        // and Switzerland aren't on ESPN any more: they come from the shared data files.)
        soc("bra.camp.paulista", "Campeonato Paulista", "PAULISTA", listOf("Paulista", "Paulistão"), color = 0xFF111111),
        soc("bra.camp.carioca", "Campeonato Carioca", "CARIOCA", listOf("Carioca", "Cariocão"), color = 0xFF0B4F2E),
        soc("bra.camp.mineiro", "Campeonato Mineiro", "MINEIRO", listOf("Mineiro"), color = 0xFF1A1A1A),
        soc("bra.camp.gaucho", "Campeonato Gaúcho", "GAUCHO", listOf("Gaúcho", "Gauchão"), color = 0xFF0B5394),
        soc("fifa.worldq.conmebol", "World Cup Qualifying (South America)", "WCQ SA", listOf("World Cup Qualifier", "World Cup Qualifying"), color = 0xFF003876, national = true),
        soc("fifa.worldq.afc", "World Cup Qualifying (Asia)", "WCQ AS", listOf("World Cup Qualifier", "World Cup Qualifying"), color = 0xFF1A3C6E, national = true),
        soc("fifa.worldq.caf", "World Cup Qualifying (Africa)", "WCQ AF", listOf("World Cup Qualifier", "World Cup Qualifying"), color = 0xFF006233, national = true),
        soc("fifa.worldq.ofc", "World Cup Qualifying (Oceania)", "WCQ OC", listOf("World Cup Qualifier", "World Cup Qualifying"), color = 0xFF1B4F72, national = true),
        soc("caf.nations", "Africa Cup of Nations", "AFCON", listOf("Africa Cup of Nations", "AFCON"), color = 0xFF006233, national = true),
        soc("caf.nations_qual", "AFCON Qualifying", "AFCON Q", listOf("AFCON Qualifier", "AFCON Qualifying", "Africa Cup of Nations Qualifier", "Africa Cup of Nations Qualifying"), color = 0xFF006233, national = true),
        soc("afc.asian.cup", "AFC Asian Cup", "ASIAN", listOf("Asian Cup"), color = 0xFF1A3C6E, national = true),
        soc("fifa.olympics", "Olympic Football", "OLY", listOf("Olympic Football", "Olympics Football"), color = 0xFF0081C8),
        soc("club.friendly", "Club Friendlies", "FRIENDLY", listOf("Club Friendly", "Pre-Season Friendly", "Friendly"), color = 0xFF33415C),
        soc("eng.fa_qual", "FA Cup Qualifying", "FA Q", listOf("FA Cup Qualifying"), color = 0xFF7A0019),
        soc("sco.challenge", "Scottish Challenge Cup", "SCO CC", listOf("Scottish Challenge Cup", "SPFL Trust Trophy"), color = 0xFF2B2D7A),
        soc("ned.2", "Eerste Divisie", "NED 2", listOf("Eerste Divisie", "Keuken Kampioen Divisie"), color = 0xFFE87722),
        soc("esp.w.1", "Liga F", "LIGA F", listOf("Liga F"), color = 0xFF7A1F5C, women = true),
        soc("fra.w.1", "Première Ligue (Women)", "FRA W", listOf("Première Ligue", "Arkema Première Ligue"), color = 0xFF1F3A93, women = true),
        soc("ned.w.1", "Vrouwen Eredivisie", "NED W", listOf("Vrouwen Eredivisie"), color = 0xFFE87722, women = true),
        soc("esp.copa_de_la_reina", "Copa de la Reina", "REINA", listOf("Copa de la Reina"), color = 0xFF7A1F5C, women = true),
        soc("uefa.w.europa", "Women's Europa Cup", "UWEC", listOf("Women's Europa Cup"), color = 0xFF0E1B4D, women = true),
        soc("can.w.nsl", "Northern Super League", "NSL", listOf("Northern Super League"), setOf("CA"), 0xFF8B0000, women = true),
        soc("bra.2", "Brasileirão Série B", "BRA 2", listOf("Serie B Brazil", "Brasileirão Série B"), color = 0xFF009C3B),
        soc("bra.copa_do_brazil", "Copa do Brasil", "CDB", listOf("Copa do Brasil"), color = 0xFF009C3B),
        soc("arg.2", "Primera Nacional (Argentina)", "ARG 2", listOf("Primera Nacional", "Nacional B"), color = 0xFF6CACE4),
        soc("arg.3", "Primera B (Argentina)", "ARG 3", listOf("Primera B Metropolitana"), color = 0xFF6CACE4),
        soc("arg.copa", "Copa Argentina", "COPA ARG", listOf("Copa Argentina"), color = 0xFF6CACE4),
        soc("col.copa", "Copa Colombia", "COPA COL", listOf("Copa Colombia"), color = 0xFFFCD116),
        soc("chi.copa_chi", "Copa Chile", "COPA CHI", listOf("Copa Chile"), color = 0xFFD52B1E),
        soc("per.1", "Liga 1 (Peru)", "PER", listOf("Liga 1 Peru", "Liga1"), color = 0xFFD91023),
        soc("par.1", "Paraguayan Primera", "PAR", listOf("Primera División Paraguay"), color = 0xFFD52B1E),
        soc("par.1.supercopa", "Supercopa Paraguay", "SUPERCOPA", listOf("Supercopa Paraguay"), color = 0xFFD52B1E),
        soc("uru.1", "Liga AUF (Uruguay)", "URU", listOf("Liga AUF", "Uruguayan Primera"), color = 0xFF0038A8),
        soc("ecu.1", "LigaPro (Ecuador)", "ECU", listOf("LigaPro", "Liga Pro Ecuador"), color = 0xFFFFD100),
        soc("bol.1", "Bolivian Primera", "BOL", listOf("Liga Profesional Boliviana"), color = 0xFF007934),
        soc("ven.1", "Venezuelan Primera", "VEN", listOf("Liga FUTVE"), color = 0xFF8B1A1A),
        soc("mex.2", "Liga de Expansión MX", "MX 2", listOf("Liga de Expansión"), color = 0xFF00543D),
        soc("gua.1", "Liga Nacional (Guatemala)", "GUA", listOf("Liga Nacional Guatemala"), color = 0xFF4997D0),
        soc("hon.1", "Liga Nacional (Honduras)", "HON", listOf("Liga Nacional Honduras"), color = 0xFF0073CF),
        soc("crc.1", "Primera División (Costa Rica)", "CRC", listOf("Liga Promérica", "Costa Rica Primera"), color = 0xFF002B7F),
        soc("slv.1", "Primera División (El Salvador)", "SLV", listOf("Primera División El Salvador"), color = 0xFF0047AB),
        // On by default in the US and "Somewhere else" (Central America); named as Concacaf does, so searching "Concacaf" finds it.
        soc("concacaf.central.american.cup", "Concacaf Central American Cup", "CAC", listOf("Central American Cup", "Copa Centroamericana"), setOf("US", "OTHER"), color = 0xFF0B2545),
        soc("ksa.kings.cup", "King's Cup (Saudi)", "KINGS", listOf("King's Cup"), color = 0xFF006C35),
        soc("ind.2", "I-League", "I-LEAGUE", listOf("I-League"), color = 0xFFFF9933),
        soc("afc.cup", "AFC Champions League Two", "ACL2", listOf("AFC Champions League Two", "ACL Two"), color = 0xFF1A3C6E),
        soc("caf.confed", "CAF Confederation Cup", "CAF CC", listOf("Confederation Cup"), color = 0xFF006233),
        soc("fifa.world.u17", "U-17 World Cup", "U17 WC", listOf("U-17 World Cup", "Under-17 World Cup"), color = 0xFF326295),
        soc("fifa.wworld.u17", "Women's U-17 World Cup", "WU17", listOf("Women's U-17 World Cup"), color = 0xFF56042C, women = true),
        soc("uefa.euro_u21_qual", "U-21 Euro Qualifying", "U21 Q", listOf("Under-21", "U21 Euro"), color = 0xFF143CDB),
        soc("fifa.wworldq.uefa", "Women's World Cup Qualifying (Europe)", "WWCQ", listOf("Women's World Cup Qualifier"), color = 0xFF56042C, women = true, national = true),
        League("soccer/usa.ncaa.m.1", Sport.FOOTBALL, "Men's College Soccer", "NCAAS", "soccer/usa.ncaa.m.1",
            guideWords = listOf("College Soccer", "NCAA Soccer"), regions = emptySet(), minutes = 120, schoolNames = true, color = 0xFF2B4C7E),
        League("soccer/usa.ncaa.w.1", Sport.FOOTBALL, "Women's College Soccer", "NCAAWS", "soccer/usa.ncaa.w.1",
            guideWords = listOf("Women's College Soccer", "NCAA Women's Soccer"), regions = emptySet(), minutes = 120, schoolNames = true, color = 0xFF5B3A8C, women = true),
        // ---- More basketball, hockey, American football, baseball
        League("basketball/nba-development", Sport.BASKETBALL, "NBA G League", "G LEAGUE", "basketball/nba-development",
            guideWords = listOf("G League"), regions = emptySet(), minutes = 130, color = 0xFF002B5C),
        League("basketball/nbl", Sport.BASKETBALL, "NBL (Australia)", "NBL", "basketball/nbl",
            guideWords = listOf("NBL"), regions = setOf("AU"), minutes = 130, color = 0xFF1A1A1A),
        League("hockey/mens-college-hockey", Sport.HOCKEY, "Men's College Hockey", "NCAAH", "hockey/mens-college-hockey",
            guideWords = listOf("College Hockey", "NCAA Hockey"), regions = emptySet(), minutes = 160, schoolNames = true, color = 0xFF2B4C7E),
        League("football/cfl", Sport.AMERICAN_FOOTBALL, "CFL", "CFL", "football/cfl",
            guideWords = listOf("CFL", "Grey Cup"), regions = setOf("CA"), minutes = 195, color = 0xFFC8102E),
        League("football/ufl", Sport.AMERICAN_FOOTBALL, "UFL", "UFL", "football/ufl",
            guideWords = listOf("UFL"), regions = emptySet(), minutes = 190, color = 0xFF0B2545),
        League("baseball/college-baseball", Sport.BASEBALL, "College Baseball", "NCAAB", "baseball/college-baseball",
            guideWords = listOf("College Baseball", "NCAA Baseball"), regions = emptySet(), minutes = 190, schoolNames = true, color = 0xFF2B4C7E),
        League("volleyball/womens-college-volleyball", Sport.VOLLEYBALL, "Women's College Volleyball", "NCAAV", "volleyball/womens-college-volleyball",
            guideWords = listOf("College Volleyball", "NCAA Volleyball"), regions = emptySet(), minutes = 120, schoolNames = true, color = 0xFF5B3A8C),
        League("lacrosse/pll", Sport.LACROSSE, "Premier Lacrosse League", "PLL", "lacrosse/pll",
            guideWords = listOf("Premier Lacrosse", "PLL"), regions = emptySet(), minutes = 120, color = 0xFF111111),
        League("lacrosse/nll", Sport.LACROSSE, "National Lacrosse League", "NLL", "lacrosse/nll",
            guideWords = listOf("National Lacrosse League", "NLL"), regions = emptySet(), minutes = 150, color = 0xFF1D3C8F),
        // ---- More US college sports (ESPN)
        League("hockey/womens-college-hockey", Sport.HOCKEY, "Women's College Hockey", "NCAAWH", "hockey/womens-college-hockey",
            guideWords = listOf("Women's College Hockey", "NCAA Women's Hockey"), regions = emptySet(), minutes = 160, schoolNames = true, color = 0xFF5B3A8C, women = true),
        League("baseball/college-softball", Sport.BASEBALL, "College Softball", "NCAASB", "baseball/college-softball",
            guideWords = listOf("College Softball", "NCAA Softball", "Softball"), regions = emptySet(), minutes = 150, schoolNames = true, color = 0xFF5B3A8C, women = true),
        League("volleyball/mens-college-volleyball", Sport.VOLLEYBALL, "Men's College Volleyball", "NCAAMV", "volleyball/mens-college-volleyball",
            guideWords = listOf("Men's College Volleyball", "NCAA Men's Volleyball"), regions = emptySet(), minutes = 120, schoolNames = true, color = 0xFF2B4C7E),
        League("lacrosse/mens-college-lacrosse", Sport.LACROSSE, "Men's College Lacrosse", "NCAAL", "lacrosse/mens-college-lacrosse",
            guideWords = listOf("College Lacrosse", "NCAA Lacrosse"), regions = emptySet(), minutes = 140, schoolNames = true, color = 0xFF2B4C7E),
        League("lacrosse/womens-college-lacrosse", Sport.LACROSSE, "Women's College Lacrosse", "NCAAWL", "lacrosse/womens-college-lacrosse",
            guideWords = listOf("Women's College Lacrosse", "NCAA Women's Lacrosse"), regions = emptySet(), minutes = 130, schoolNames = true, color = 0xFF5B3A8C, women = true),
        // ---- Big tournaments (ESPN): only while they're on
        League("hockey/olympics-mens-ice-hockey", Sport.HOCKEY, "Olympic Hockey", "OLY", "hockey/olympics-mens-ice-hockey",
            guideWords = listOf("Olympic Hockey", "Olympics Ice Hockey", "Men's Ice Hockey"), regions = emptySet(), minutes = 160, color = 0xFF0081C8, national = true),
        League("hockey/olympics-womens-ice-hockey", Sport.HOCKEY, "Olympic Women's Hockey", "OLY W", "hockey/olympics-womens-ice-hockey",
            guideWords = listOf("Women's Olympic Hockey", "Women's Ice Hockey"), regions = emptySet(), minutes = 160, color = 0xFF0081C8, women = true, national = true),
        League("baseball/world-baseball-classic", Sport.BASEBALL, "World Baseball Classic", "WBC", "baseball/world-baseball-classic",
            guideWords = listOf("World Baseball Classic", "WBC"), regions = emptySet(), minutes = 190, color = 0xFF0A2240, national = true),
        // ---- Winter baseball (from late October) and more college sports
        League("baseball/dominican-winter-league", Sport.BASEBALL, "Dominican Winter League", "LIDOM", "baseball/dominican-winter-league",
            guideWords = listOf("LIDOM", "Dominican Winter League", "Liga Dominicana"), regions = emptySet(), minutes = 190, color = 0xFF002D62),
        League("baseball/puerto-rican-winter-league", Sport.BASEBALL, "Puerto Rican Winter League", "LBPRC", "baseball/puerto-rican-winter-league",
            guideWords = listOf("LBPRC", "Puerto Rico Winter League"), regions = emptySet(), minutes = 190, color = 0xFFED0A3F),
        League("baseball/venezuelan-winter-league", Sport.BASEBALL, "Venezuelan Winter League", "LVBP", "baseball/venezuelan-winter-league",
            guideWords = listOf("LVBP", "Venezuelan Winter League"), regions = emptySet(), minutes = 190, color = 0xFF8B1A1A),
        League("baseball/mexican-winter-league", Sport.BASEBALL, "Mexican Pacific League", "LMP", "baseball/mexican-winter-league",
            guideWords = listOf("LMP", "Liga Mexicana del Pacífico", "Mexican Pacific League"), regions = emptySet(), minutes = 190, color = 0xFF00543D),
        League("baseball/caribbean-series", Sport.BASEBALL, "Caribbean Series", "SERIE C", "baseball/caribbean-series",
            guideWords = listOf("Caribbean Series", "Serie del Caribe"), regions = emptySet(), minutes = 190, color = 0xFF0B5394),
        League("field-hockey/womens-college-field-hockey", Sport.OTHER, "College Field Hockey", "NCAAFH", "field-hockey/womens-college-field-hockey",
            guideWords = listOf("Field Hockey"), regions = emptySet(), minutes = 100, schoolNames = true, color = 0xFF5B3A8C, women = true),
        League("golf/ntw", Sport.GOLF, "Korn Ferry Tour", "KFT", "golf/ntw", LeagueKind.EVENT, guideWords = listOf("Korn Ferry Tour"),
            regions = emptySet(), minutes = 300, color = 0xFF003865),
        League("baseball/llb", Sport.BASEBALL, "Little League World Series", "LLWS", "baseball/llb",
            guideWords = listOf("Little League World Series", "Little League"), regions = emptySet(), minutes = 150, color = 0xFF0B5394),
        // ---- Hockey below the NHL and juniors (HockeyTech: the leagues' own live scores)
        League("hockeytech/ahl", Sport.HOCKEY, "AHL", "AHL", "hockeytech/ahl", guideWords = listOf("AHL", "American Hockey League"),
            regions = NA, minutes = 150, color = 0xFF003E7E),
        League("hockeytech/pwhl", Sport.HOCKEY, "PWHL", "PWHL", "hockeytech/pwhl", guideWords = listOf("PWHL", "Professional Women's Hockey"),
            regions = NA, minutes = 150, color = 0xFF2E1A47, women = true),
        League("hockeytech/echl", Sport.HOCKEY, "ECHL", "ECHL", "hockeytech/echl", guideWords = listOf("ECHL"),
            regions = emptySet(), minutes = 150, color = 0xFF1C3F94),
        League("hockeytech/ohl", Sport.HOCKEY, "OHL", "OHL", "hockeytech/ohl", guideWords = listOf("OHL", "Ontario Hockey League"),
            regions = emptySet(), minutes = 150, color = 0xFF0B3D91),
        League("hockeytech/whl", Sport.HOCKEY, "WHL", "WHL", "hockeytech/whl", guideWords = listOf("WHL", "Western Hockey League"),
            regions = emptySet(), minutes = 150, color = 0xFF111111),
        League("hockeytech/lhjmq", Sport.HOCKEY, "QMJHL", "QMJHL", "hockeytech/lhjmq", guideWords = listOf("QMJHL", "LHJMQ"),
            regions = emptySet(), minutes = 150, color = 0xFF003DA5),
        League("hockeytech/ushl", Sport.HOCKEY, "USHL", "USHL", "hockeytech/ushl", guideWords = listOf("USHL"),
            regions = emptySet(), minutes = 150, color = 0xFF002868),
        // ---- Minor League Baseball (MLB's own live scores)
        League("milb/11", Sport.BASEBALL, "Triple-A", "AAA", "milb/11", guideWords = listOf("Triple-A", "MiLB", "Minor League Baseball"),
            regions = emptySet(), minutes = 170, color = 0xFF0A2240),
        League("milb/12", Sport.BASEBALL, "Double-A", "AA", "milb/12", guideWords = listOf("Double-A", "MiLB"),
            regions = emptySet(), minutes = 170, color = 0xFF0A2240),
        League("milb/13", Sport.BASEBALL, "High-A", "HIGH-A", "milb/13", guideWords = listOf("High-A", "MiLB"),
            regions = emptySet(), minutes = 170, color = 0xFF0A2240),
        League("milb/14", Sport.BASEBALL, "Single-A", "A", "milb/14", guideWords = listOf("Single-A", "MiLB"),
            regions = emptySet(), minutes = 170, color = 0xFF0A2240),
        // ---- More events
        League("mma/pfl", Sport.FIGHTING, "PFL", "PFL", "mma/pfl", LeagueKind.EVENT, guideWords = listOf("PFL", "Professional Fighters League"),
            regions = emptySet(), minutes = 240, color = 0xFF111111),
        League("racing/nascar-secondary", Sport.RACING, "NASCAR O'Reilly Series", "NXS", "racing/nascar-secondary", LeagueKind.EVENT,
            guideWords = listOf("O'Reilly Auto Parts Series", "Xfinity Series"), regions = emptySet(), minutes = 150, color = 0xFF007AC2),
        League("racing/nascar-truck", Sport.RACING, "NASCAR Truck Series", "TRUCKS", "racing/nascar-truck", LeagueKind.EVENT,
            guideWords = listOf("Truck Series"), regions = emptySet(), minutes = 120, color = 0xFF007AC2),
        League("golf/liv", Sport.GOLF, "LIV Golf", "LIV", "golf/liv", LeagueKind.EVENT, guideWords = listOf("LIV Golf"),
            regions = emptySet(), minutes = 300, color = 0xFF111111),
        League("golf/champions-tour", Sport.GOLF, "PGA Tour Champions", "CHAMPS", "golf/champions-tour", LeagueKind.EVENT,
            guideWords = listOf("PGA Tour Champions"), regions = emptySet(), minutes = 300, color = 0xFF003865),
        // ---- Fighting
        League("mma/ufc", Sport.FIGHTING, "UFC", "UFC", "mma/ufc", LeagueKind.EVENT, guideWords = listOf("UFC"),
            regions = EVERYWHERE, minutes = 300, color = 0xFFD20A0A),
        // A fight card's listed time is when the card starts; the main event is often 5 or 6 hours later.
        League("guide/boxing", Sport.FIGHTING, "Boxing", "BOXING", guideWords = listOf("Boxing"), regions = EVERYWHERE,
            guideOnly = true, fixtureSlug = "boxing", kind = LeagueKind.EVENT, minutes = 420, color = 0xFF7A1F1F),
        // ---- Wrestling (from the guide: weekly shows and big events)
        League("guide/wwe", Sport.WRESTLING, "WWE", "WWE",
            guideWords = listOf("WWE", "SmackDown", "Monday Night Raw", "WWE Raw", "NXT", "WrestleMania", "Royal Rumble", "SummerSlam", "Survivor Series"),
            regions = EVERYWHERE, guideOnly = true, kind = LeagueKind.EVENT, minutes = 120, color = 0xFF1C1C1C, liveByDefault = true),
        League("guide/aew", Sport.WRESTLING, "AEW", "AEW",
            guideWords = listOf("AEW", "AEW Dynamite", "AEW Collision", "AEW Rampage", "All Elite Wrestling"),
            regions = EVERYWHERE, guideOnly = true, kind = LeagueKind.EVENT, minutes = 120, color = 0xFF8C6D1F, liveByDefault = true),
        League("guide/tna", Sport.WRESTLING, "TNA", "TNA",
            guideWords = listOf("TNA", "TNA iMPACT", "TNA Wrestling", "Impact Wrestling",
                "Destination X", "Bound For Glory", "TNA+"),
            regions = EVERYWHERE, guideOnly = true, kind = LeagueKind.EVENT,
            minutes = 180, color = 0xFFB31B1B, liveByDefault = true),
        League("guide/wrestling", Sport.WRESTLING, "Wrestling", "WRESTLING", guideWords = listOf("NJPW", "Wrestling"),
            regions = setOf("US", "CA", "UK", "OTHER"), guideOnly = true, kind = LeagueKind.EVENT, color = 0xFF3A3A3A),
        // ---- Racing
        League("racing/f1", Sport.RACING, "Formula 1", "F1", "racing/f1", LeagueKind.EVENT,
            guideWords = listOf("Formula 1", "F1", "Grand Prix"), regions = EVERYWHERE, minutes = 120, color = 0xFFE10600),
        League("racing/nascar-premier", Sport.RACING, "NASCAR Cup", "NASCAR", "racing/nascar-premier", LeagueKind.EVENT,
            guideWords = listOf("NASCAR"), regions = US, minutes = 210, color = 0xFF007AC2),
        League("racing/irl", Sport.RACING, "IndyCar", "INDY", "racing/irl", LeagueKind.EVENT, guideWords = listOf("IndyCar"),
            regions = US, minutes = 180, color = 0xFF1E1E1E),
        League("guide/motogp", Sport.RACING, "MotoGP", "MOTOGP", guideWords = listOf("MotoGP"), regions = setOf("UK", "IE", "AU", "OTHER"),
            guideOnly = true, fixtureSlug = "motogp", kind = LeagueKind.EVENT, color = 0xFF231F20),
        // ---- Golf and tennis
        League("golf/pga", Sport.GOLF, "PGA Tour", "PGA", "golf/pga", LeagueKind.EVENT, guideWords = listOf("PGA Tour", "Golf"),
            regions = EVERYWHERE, minutes = 360, color = 0xFF003865),
        League("golf/eur", Sport.GOLF, "DP World Tour", "DPWT", "golf/eur", LeagueKind.EVENT, guideWords = listOf("DP World Tour", "Golf"),
            regions = setOf("UK", "IE", "OTHER"), minutes = 360, color = 0xFF0A1F44),
        League("golf/lpga", Sport.GOLF, "LPGA Tour", "LPGA", "golf/lpga", LeagueKind.EVENT, guideWords = listOf("LPGA", "Golf"),
            regions = US, minutes = 300, color = 0xFF00205B),
        League("tennis/atp", Sport.TENNIS, "ATP Tour", "ATP", "tennis/atp", LeagueKind.EVENT, guideWords = listOf("ATP", "Tennis"),
            regions = EVERYWHERE, minutes = 600, color = 0xFF003A70),
        League("tennis/wta", Sport.TENNIS, "WTA Tour", "WTA", "tennis/wta", LeagueKind.EVENT, guideWords = listOf("WTA", "Tennis"),
            regions = EVERYWHERE, minutes = 600, color = 0xFF6A1B9A),
        // ---- Found in your guide (ESPN doesn't cover these)
        League("guide/rugby-union", Sport.RUGBY, "Rugby Union", "RUGBY",
            guideWords = listOf("Rugby Union"),
            regions = setOf("UK", "IE", "AU", "OTHER"), guideOnly = true, fixtureSlug = "rugby-union", kind = LeagueKind.EVENT, color = 0xFF0B4F2E),
        League("guide/rugby-league", Sport.RUGBY, "Rugby League", "RL",
            guideWords = listOf("Rugby League", "Super League", "NRL", "Challenge Cup", "State of Origin"),
            regions = setOf("UK", "AU", "OTHER"), guideOnly = true, fixtureSlug = "rugby-league", kind = LeagueKind.EVENT, color = 0xFF1D3C8F),
        League("guide/cricket", Sport.CRICKET, "Cricket", "CRICKET",
            guideWords = listOf("Cricket", "Test Match", "The Ashes", "IPL", "T20", "The Hundred", "ODI"),
            regions = setOf("UK", "IE", "AU", "OTHER"), guideOnly = true, fixtureSlug = "cricket", kind = LeagueKind.EVENT, color = 0xFF0E5A3A),
        League("guide/darts", Sport.DARTS, "Darts", "DARTS", guideWords = listOf("Darts"),
            regions = setOf("UK", "IE", "AU", "OTHER"), guideOnly = true, fixtureSlug = "darts", kind = LeagueKind.EVENT, color = 0xFF0F3D2E),
        League("guide/snooker", Sport.SNOOKER, "Snooker", "SNOOKER", guideWords = listOf("Snooker"),
            regions = setOf("UK", "IE", "OTHER"), guideOnly = true, fixtureSlug = "snooker", kind = LeagueKind.EVENT, color = 0xFF145A32),
        League("guide/horse-racing", Sport.OTHER, "Horse Racing", "RACING",
            guideWords = listOf("Horse Racing", "ITV Racing", "Racing TV", "Live Racing"),
            regions = setOf("UK", "IE", "AU", "OTHER"), guideOnly = true, fixtureSlug = "horse-racing", kind = LeagueKind.EVENT, color = 0xFF5D4037),
        League("guide/cycling", Sport.OTHER, "Cycling", "CYCLING", guideWords = listOf("Cycling", "Tour de France", "Giro", "Vuelta"),
            regions = setOf("UK", "IE", "OTHER"), guideOnly = true, fixtureSlug = "cycling", kind = LeagueKind.EVENT, color = 0xFFF2C200)
    )


    /** Every league by id, for the lookups below. */
    private val byId: Map<String, League> = leagues.associateBy { it.id }

    fun league(leagueId: String): League? = byId[leagueId]

    /**
     * Leagues whose team ids are shared: ESPN's football (soccer) competitions all use the same
     * club and country ids; the non-league files use TheSportsDB's. Other sports: the league itself.
     */
    fun teamFamily(leagueId: String): String = when {
        leagueId.startsWith("tsdb/") -> "tsdb"
        leagueId.startsWith("soccer/") -> "soccer"
        // ESPN's rugby competitions share team ids too (England is 1 in all of them).
        leagueId.startsWith("rugby/") -> "rugby"
        leagueId.startsWith("lacrosse/") -> "lacrosse"
        else -> leagueId
    }

    val regions: List<Pair<String, String>> =
        listOf(
            "US" to "United States",
            "UK" to "United Kingdom",
            "IE" to "Ireland",
            "CA" to "Canada",
            "AU" to "Australia & New Zealand",
            "OTHER" to "Somewhere else",
        )

    fun deviceRegion(country: String): String = when (val code = country.uppercase()) {
        "GB", "UK" -> "UK"
        "NZ", "AU" -> "AU"
        "US", "CA", "IE" -> code
        else -> "OTHER"
    }

    fun regionName(code: String): String = regions.firstOrNull { it.first == code }?.second ?: code

    /** The leagues shown for a region. */
    fun forRegion(region: String): List<League> =
        leagues.filter { region in it.regions || region == "OTHER" && it.regions == EVERYWHERE }

    /** Leagues of one sport, in catalogue order. */
    fun ofSport(sport: Sport): List<League> = leagues.filter { it.sport == sport }

    /**
     * Every league in the order the viewer's region cares about it, ported from the reference
     * `ordered`.
     *
     * The Sports page's sections and the day's sport row are both in this order, so it decides
     * what a viewer sees first: in the UK football comes before the NFL, in Australia the AFL
     * does, in Canada hockey does. A sport the region's list does not name keeps its enum order
     * after those that are named, which is stable rather than arbitrary.
     */
    fun ordered(settings: LiveTvSportsSettings, deviceRegionCode: String = ""): List<League> {
        val region = regionOf(settings, deviceRegionCode)
        val first: List<Sport> = when (region) {
            "UK", "IE" -> listOf(
                Sport.FOOTBALL, Sport.RUGBY, Sport.CRICKET, Sport.DARTS, Sport.SNOOKER,
                Sport.RACING, Sport.FIGHTING, Sport.WRESTLING, Sport.GOLF, Sport.TENNIS,
            )
            "AU" -> listOf(Sport.AUSSIE_RULES, Sport.RUGBY, Sport.CRICKET, Sport.FOOTBALL, Sport.BASKETBALL)
            "CA" -> listOf(Sport.HOCKEY, Sport.AMERICAN_FOOTBALL, Sport.BASKETBALL, Sport.BASEBALL)
            else -> listOf(Sport.AMERICAN_FOOTBALL, Sport.BASKETBALL, Sport.BASEBALL, Sport.HOCKEY, Sport.FOOTBALL)
        }
        return leagues.sortedBy { league ->
            first.indexOf(league.sport).let { if (it < 0) 100 + league.sport.ordinal else it }
        }
    }

    /**
     * Leagues the viewer follows something in, ported from the reference `followedLeagueIds`.
     *
     * A followed team pulls in its own league and the other competitions its club or country also
     * plays in: a Premier League club plays in the Champions League and the FA Cup, and a country
     * plays qualifiers and friendlies, all under the same team id. Following the club once should
     * therefore show its cup games too, or half its season is missing from My Teams.
     */
    fun followedLeagueIds(follows: LiveTvSportsFollows): Set<String> {
        val out = LinkedHashSet<String>()
        follows.teams.forEach { team ->
            out += team.leagueId
            out += relatedLeagues(team.leagueId)
        }
        out += follows.leagues
        out += follows.pins
        return out
    }

    /**
     * The leagues worth keeping fresh for this viewer, ported from the reference `activeLeagues`:
     * the region's leagues in its order, plus anything followed even if the region would hide it.
     */
    fun activeLeagues(
        settings: LiveTvSportsSettings,
        follows: LiveTvSportsFollows,
        deviceRegionCode: String = "",
    ): List<League> {
        val mine = followedLeagueIds(follows)
        return ordered(settings, deviceRegionCode).filter {
            shown(it, settings, deviceRegionCode) || it.id in mine
        }
    }

    /** The sports in the region's order, each once (the reference `sportsOrder`). */
    fun sportsOrder(settings: LiveTvSportsSettings, deviceRegionCode: String = ""): List<Sport> =
        ordered(settings, deviceRegionCode).map { it.sport }.distinct()

    /**
     * Whether a league appears in All Events.
     *
     * [LiveTvSportsSettings.hiddenLeagues] holds a plain league id for one taken off that the
     * region would normally show, and "+id" for one added from outside the region. Two separate
     * conventions rather than one flag, because "off" and "on elsewhere" are not opposites of the
     * same state: a league outside your region is off by default and has to be opted into.
     */
    fun shown(league: League, settings: LiveTvSportsSettings, deviceRegionCode: String): Boolean {
        val inRegion = regionOf(settings, deviceRegionCode) in league.regions
        return when {
            inRegion && league.id in settings.hiddenLeagues -> false
            !inRegion && "+${league.id}" in settings.hiddenLeagues -> true
            else -> inRegion
        }
    }

    /**
     * Turns a league on or off for All Events, returning the settings to store.
     *
     * In-region leagues are taken off by plain id and outside ones are added as "+id", which is
     * [shown]'s two conventions read backwards. Toggling also clears the opposite marker: a league
     * added from outside the region and then switched off must not leave its "+id" behind, or it
     * would come back the next time the region changed.
     */
    fun toggleShown(
        league: League,
        settings: LiveTvSportsSettings,
        deviceRegionCode: String = "",
    ): LiveTvSportsSettings {
        val inRegion = regionOf(settings, deviceRegionCode) in league.regions
        val set = settings.hiddenLeagues.toMutableSet()
        if (shown(league, settings, deviceRegionCode)) {
            set.remove("+" + league.id)
            if (inRegion) set.add(league.id)
        } else {
            set.remove(league.id)
            if (!inRegion) set.add("+" + league.id)
        }
        return settings.copy(hiddenLeagues = set)
    }

    /** The region in effect: the one chosen, or the device's own country. */
    fun regionOf(settings: LiveTvSportsSettings, deviceRegionCode: String): String =
        settings.region.ifBlank { deviceRegionCode }

    /**
     * Leagues related to [leagueId] — the same competitions' cup and European fixtures.
     *
     * A viewer following a club wants its cup games too, but the league feeds are separate, so
     * following the league alone would miss them.
     */
    fun relatedLeagues(leagueId: String): List<String> {
        val league = league(leagueId) ?: return emptyList()
        val out = when {
            league.national -> leagues.filter { it.national && it.nationalGroup == league.nationalGroup }.map { it.id }
            leagueId.startsWith("soccer/eng.w") -> listOf("soccer/eng.w.fa", "soccer/eng.w.league_cup", "soccer/uefa.wchampions")
            leagueId in setOf("soccer/eng.2", "soccer/eng.3", "soccer/eng.4", "soccer/eng.5") ->
                listOf("soccer/eng.fa", "soccer/eng.league_cup", "soccer/eng.trophy")
            leagueId.startsWith("soccer/eng.") ->
                uefaClub + listOf("soccer/eng.fa", "soccer/eng.league_cup", "soccer/uefa.super_cup", "soccer/eng.charity", "soccer/fifa.cwc")
            leagueId.startsWith("soccer/sco.") ->
                uefaClub + listOf("soccer/sco.tennents", "soccer/sco.cis")
            else -> emptyList()
        }
        return out.filter { it != leagueId && league(it) != null }
    }

    /** Europe's club competitions, which every domestic league's teams also play in. */
    private val uefaClub = listOf(
        "soccer/uefa.champions",
        "soccer/uefa.europa",
        "soccer/uefa.europa.conf",
    )

    // ---------------------------------------------------------------- name matching

    /**
     * A title or description normalised for whole-word matching: lower case, "&" read as "and",
     * everything that is not a letter or digit turned into a single space, and the result padded
     * with a space at each end.
     *
     * The padding is what makes [hasWord] a plain `indexOf` rather than a regex: a term is a whole
     * word when it is surrounded by spaces, and the padding gives the first and last word a space
     * to sit against.
     *
     * Plain ASCII text (nearly every guide title) takes a single pass that produces the same
     * result. The general path, which strips combining marks, is much slower, and this runs for
     * every show in the guide.
     */

    /**
     * Small raised letters some guides put in titles ("ᴸᴵⱽᴱ", "ᴺᴱᵂ", "ʟɪᴠᴇ"): superscript and
     * small-capital letters, and the ordinary letter each one stands for.
     *
     * The two strings are index-aligned at 83 characters each — checked, because a mismatch
     * fails silently and a name quietly stops matching instead of erroring.
     */
    private const val SMALL = "ᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᶦᶫᶰᶸᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢ⁰¹²³⁴⁵⁶⁷⁸⁹⁺"
    private const val PLAIN = "abdeghijklmnoprtuvwabcdefghijklmnoprstuvwxyzilnuabcdefghijklmnoprstuvwyz0123456789+"
    private val smallRun = Regex("[$SMALL]+(?:\\s*[$SMALL]+)*")

    /** The word a run of small raised letters spells ("ᴸᴵⱽᴱ" -> "live"). */
    private fun plainOf(run: String): String = buildString {
        for (ch in run) {
            val index = SMALL.indexOf(ch)
            when {
                index >= 0 -> append(PLAIN[index])
                ch.isWhitespace() -> append(' ')
            }
        }
    }

    /** Small raised letters as ordinary ones, as their own word ("Collision ᴸᴵⱽᴱ" -> "Collision live"). */
    fun plainSmall(text: String): String {
        if (text.none { it in SMALL }) return text
        return text.replace(smallRun) { match -> " " + plainOf(match.value) + " " }
    }

    private val ALIASES: Map<String, List<String>> = mapOf(
        "manchester united" to listOf("man utd", "man united", "man u"),
        "manchester city" to listOf("man city"),
        "tottenham hotspur" to listOf("tottenham", "spurs"),
        "wolverhampton wanderers" to listOf("wolves", "wolverhampton"),
        "brighton and hove albion" to listOf("brighton"),
        "west ham united" to listOf("west ham"),
        "newcastle united" to listOf("newcastle"),
        "nottingham forest" to listOf("nottm forest", "nottingham f"),
        "leicester city" to listOf("leicester"),
        "leeds united" to listOf("leeds"),
        "sheffield united" to listOf("sheff utd", "sheffield utd"),
        "sheffield wednesday" to listOf("sheff wed", "sheffield wed"),
        "queens park rangers" to listOf("qpr"),
        "west bromwich albion" to listOf("west brom", "wba"),
        "afc bournemouth" to listOf("bournemouth"),
        "ipswich town" to listOf("ipswich"),
        "luton town" to listOf("luton"),
        "aston villa" to listOf("villa"),
        "crystal palace" to listOf("palace"),
        "paris saint germain" to listOf("psg", "paris sg", "paris st germain"),
        "internazionale" to listOf("inter milan", "internazionale milano"),
        "bayern munich" to listOf("bayern", "fc bayern", "bayern munchen"),
        "borussia dortmund" to listOf("dortmund", "bvb"),
        "bayer leverkusen" to listOf("leverkusen"),
        "atletico madrid" to listOf("atletico", "atleti"),
        "barcelona" to listOf("barca", "fc barcelona"),
        "celtic" to listOf("celtic fc"),
        "rangers" to listOf("rangers fc"),
        "inter miami cf" to listOf("inter miami"),
        "la galaxy" to listOf("galaxy"),
        "los angeles fc" to listOf("lafc"),
        "new york red bulls" to listOf("red bulls", "ny red bulls"),
        "new york city fc" to listOf("nycfc", "nyc fc"),
    )

    /** "FC", "AFC" and similar on the end or start of names: guides often leave them off. */
    private val CLUB_BITS = Regex("""^(fc|afc|cf|sc|ac|ss|ssc|as|rc|cd|ca|sv|vfb|vfl|tsg|1 fc) | (fc|afc|cf|sc)$""")

    /**
     * How a guide might name [team]: strong names (enough on their own, with the other team) and
     * weak ones (a city: Detroit plays four sports). College teams go by their school.
     *
     * A club's "FC"/"AFC" is dropped from its strong names because guides often leave it off; a
     * college team goes by its school first, since "Michigan" is what a listing says, not
     * "Michigan Wolverines".
     */
    fun teamNames(team: TeamInfo, league: League): Pair<List<String>, List<String>> {
        val strong = LinkedHashSet<String>()
        val weak = LinkedHashSet<String>()
        fun n(s: String?): String? = s?.let { norm(it).trim() }?.takeIf { it.length >= 3 }
        val full = n(team.fullName)
        full?.let { strong += it; strong += it.replace(CLUB_BITS, "").trim() }
        val nick = n(team.name)
        val loc = n(team.location)
        if (league.schoolNames) {
            loc?.let { strong += it }
            nick?.let { if (loc == null || nick != loc) weak += it }
        } else if (league.sport == Sport.FOOTBALL) {
            nick?.let { strong += it; strong += it.replace(CLUB_BITS, "").trim() }
            loc?.let { if (loc != nick) weak += it }
        } else {
            nick?.let { if (it != loc) strong += it }
            loc?.let { weak += it }
        }
        listOfNotNull(full, nick).forEach { k -> ALIASES[k]?.let { strong += it } }
        strong.removeAll { it.length < 3 }
        weak.removeAll(strong)
        return strong.toList() to weak.toList()
    }

    fun norm(text: String): String {
        if (text.all { it.code < 128 }) return asciiNorm(text)
        // The raised letters go first, so a show listed as "Collision ᴸᴵⱽᴱ" is still found by
        // a search for "collision". The reference did this before folding accents, and the order
        // matters: folding first would not touch them.
        val lowered = foldAccents(plainSmall(text)).lowercase().replace("&", " and ")
        val stripped = buildString(lowered.length) {
            for (char in lowered) {
                if (char.isLetterOrDigit()) append(char) else append(' ')
            }
        }
        return " " + stripped.replace(spaces, " ").trim() + " "
    }

    private fun asciiNorm(text: String): String {
        val out = StringBuilder(text.length + 8).append(' ')
        var space = true
        for (original in text) {
            val char = if (original in 'A'..'Z') original + 32 else original
            when {
                char in 'a'..'z' || char in '0'..'9' -> {
                    out.append(char)
                    space = false
                }
                char == '&' -> {
                    if (!space) out.append(' ')
                    out.append("and ")
                    space = true
                }
                !space -> {
                    out.append(' ')
                    space = true
                }
            }
        }
        // Only pad the end when the text ended on a word. An empty title stays the single leading
        // space rather than gaining a second one: a padded empty string is what hasWord compares
        // against, and "  " would match nothing at all.
        if (!space) out.append(' ')
        return out.toString()
    }

    /**
     * Accented letters folded to their plain form.
     *
     * commonMain has no java.text.Normalizer, so this covers the Latin ranges a guide actually
     * uses rather than pretending to be a full Unicode decomposition. A guide title is matched
     * against a team or league name; anything outside these ranges falls through unchanged, which
     * at worst means that one show is not matched, never that the wrong show is.
     */
    private fun foldAccents(text: String): String = buildString(text.length) {
        for (char in text) {
            val code = char.code
            when (code) {
                // Latin-1 Supplement letters, the ones a guide actually uses.
                in 0xC0..0xFF -> append(foldLatin1(code - 0xC0))
                // Latin Extended-A: each block is one base letter with its accents.
                in 0x100..0x17F -> append(foldExtendedA(code - 0x100))
                else -> append(char)
            }
        }
    }

    /**
     * The plain form of U+00C0..U+00FF, indexed by `code - 0xC0`.
     *
     * Generated from Unicode itself rather than written by hand, and checked against it: the
     * reference decomposed with Normalizer(NFD) and then replaced every non-ASCII-alphanumeric
     * with a space, so a letter that decomposes to a plain ASCII base folds to it (é -> e) and
     * one that does not (æ, ß, ø, ø, þ, ð) becomes a separator instead. Folding those to "ae",
     * "ss", "o" and so on - the obvious thing to write - would not match the reference, and a
     * title that once matched would stop.
     */
    private fun foldLatin1(index: Int): String = when (index) {
        in 0..5, in 32..37 -> "a"
        6, 16, in 23..24, in 30..31, 38, 48, in 55..56, 62 -> " "
        7, 39 -> "c"
        in 8..11, in 40..43 -> "e"
        in 12..15, in 44..47 -> "i"
        17, 49 -> "n"
        in 18..22, in 50..54 -> "o"
        in 25..28, in 57..60 -> "u"
        29, 61, 63 -> "y"
        else -> " "
    }

    /**
     * The plain form of U+0100..U+017F, indexed by `code - 0x100`, generated and checked the
     * same way as [foldLatin1].
     */
    private fun foldExtendedA(index: Int): String = when (index) {
        in 0..5 -> "a"
        in 6..13 -> "c"
        in 14..15 -> "d"
        in 16..17, in 38..39, in 49..51, 56, in 63..66, in 73..75, in 82..83, in 102..103,
        127 -> " "
        in 18..27 -> "e"
        in 28..35 -> "g"
        in 36..37 -> "h"
        in 40..48 -> "i"
        in 52..53 -> "j"
        in 54..55 -> "k"
        in 57..62 -> "l"
        in 67..72 -> "n"
        in 76..81 -> "o"
        in 84..89 -> "r"
        in 90..97 -> "s"
        in 98..101 -> "t"
        in 104..115 -> "u"
        in 116..117 -> "w"
        in 118..120 -> "y"
        in 121..126 -> "z"
        else -> " "
    }

    /**
     * Whether [term] appears in [normText] as a whole word.
     *
     * [normText] must already be normalised by [norm], which pads it with spaces; the search is
     * then a literal `indexOf` with space boundaries, without allocating a padded term per lookup.
     */
    /**
     * A show's name without the date some schedules put in it: "NXT - October 20th 2026" -> "NXT",
     * "Raw: 20/10/2026" -> "Raw", "SmackDown (Oct 24, 2026)" -> "SmackDown". The card shows the
     * date anyway. A name that is only a date is left as it is.
     */
    fun withoutAirDate(title: String): String {
        val month = """(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?"""
        val day = """\d{1,2}(?:st|nd|rd|th)?"""
        val date = listOf(
            """$month\s+$day,?\s+\d{4}""",
            """$day\s+$month,?\s+\d{4}""",
            """\d{4}-\d{2}-\d{2}""",
            """\d{1,2}[/.]\d{1,2}[/.]\d{2,4}""",
        ).joinToString("|")
        val trailing = Regex("""\s*(?:[\-–—:|,]\s*)?\(?(?:$date)\)?\s*$""", RegexOption.IGNORE_CASE)
        val out = title.replace(trailing, "").trim().trimEnd('-', '–', '—', ':', '|', ',').trim()
        return out.ifBlank { title }
    }

    /**
     * A wrestling show's headline: without the promotion in front (its logo is beside it) and
     * without the episode number. A special episode's own name wins: "Collision #168 Fright Night
     * Collision" -> "Fright Night Collision", "RAW #1743" -> "RAW".
     */
    fun wrestlingHeadline(title: String): String {
        val t = withoutAirDate(title)
            .replace(Regex("""(?i)^\s*(wwe|aew|tna|njpw)\s*[:\-–]?\s*"""), "")
            .trim()
        val m = Regex("""^(.*?)\s*#\s*\d+\s*(.*)$""").find(t)
        val out = if (m != null) m.groupValues[2].trim().ifBlank { m.groupValues[1].trim() } else t
        return out.ifBlank { title }
    }

    private val FIGHT_NOISE = setOf(
        "boxing", "fight", "fights", "night", "card", "main", "event", "live", "title", "world", "championship",
        "undercard", "prelims", "preliminary", "presents", "from", "replay", "full", "saturday", "friday", "sunday",
        "season", "riyadh", "zuffa", "showdown", "heavyweight", "middleweight", "welterweight", "lightweight",
        "featherweight", "bantamweight", "flyweight", "cruiserweight", "rematch", "undisputed", "unified", "bout",
    )

    /**
     * A fight's two sides ("Canelo Alvarez vs Christian Mbilli" -> the two fighters' names), or null
     * when the title is not a two-sided fight.
     *
     * Event channels are named after the fighters and rarely say "Boxing", so naming both is enough
     * to recognise the show. Words shorter than four letters and the fight vocabulary around them
     * ("main card", "title") are dropped, or every card would match every other.
     */
    fun fightSides(title: String): Pair<List<String>, List<String>>? {
        val parts = norm(title).trim().split(" vs ", " v ", " versus ")
        if (parts.size != 2) return null
        fun words(part: String) = part.trim().split(' ')
            .filter { w -> w.length >= 4 && w.any { it.isLetter() } && w !in FIGHT_NOISE }
            .distinct()
        val a = words(parts[0])
        val b = words(parts[1])
        return if (a.isEmpty() || b.isEmpty()) null else a to b
    }

    fun hasWord(normText: String, term: String): Boolean {
        if (term.isBlank()) return false
        var at = normText.indexOf(term)
        while (at >= 0) {
            val end = at + term.length
            if (at > 0 && end < normText.length && normText[at - 1] == ' ' && normText[end] == ' ') return true
            // A later whole-word match must begin after an ASCII space.
            val boundary = normText.indexOf(' ', at)
            if (boundary < 0) return false
            at = normText.indexOf(term, boundary + 1)
        }
        return false
    }

    private val spaces = Regex(" +")
}

/**
 * A football (soccer) league from ESPN.
 *
 * Ported from the reference's own `soc` helper, which every football league in the catalogue was
 * written with.
 *
 * The minutes are not arbitrary: a cup tie can go to extra time and penalties, so cups are given
 * 125 minutes and league games 115 — two 45-minute halves plus stoppage, half-time and the walk-out.
 * A cup game given a league's length shows as finished while it is still being played, which
 * prunes it from the guide and from the sports page.
 */
private fun soc(
    path: String,
    name: String,
    short: String,
    words: List<String>,
    regions: Set<String> = emptySet(),
    color: Long = 0xFF2A2F3A,
    women: Boolean = false,
    national: Boolean = false,
): League = League(
    id = "soccer/$path",
    sport = Sport.FOOTBALL,
    name = name,
    short = short,
    espnPath = "soccer/$path",
    guideWords = words,
    regions = regions,
    minutes = if (
        path.contains("cup") || path.contains("copa") || path.contains("pokal") ||
        path.contains("taca") || path.contains("coupe")
    ) {
        125
    } else {
        115
    },
    color = color,
    women = women,
    national = national,
)

/**
 * A rugby union league from TheSportsDB.
 *
 * Ported from the reference's own `rug` helper, which every union league in the catalogue was
 * written with. Dropping it would have left thirteen leagues referring to a function that does
 * not exist, which is exactly what the compiler caught.
 *
 * Rugby union's minutes (110) and default colour are the reference's; the caller overrides the
 * colour when it has a better one.
 */
private fun rug(
    id: String,
    name: String,
    short: String,
    words: List<String>,
    regions: Set<String> = emptySet(),
    color: Long = 0xFF1B4332,
    women: Boolean = false,
    national: Boolean = false,
): League = League(
    id = "rugby/$id",
    sport = Sport.RUGBY,
    name = name,
    short = short,
    espnPath = "rugby/$id",
    guideWords = words,
    regions = regions,
    minutes = 110,
    color = color,
    women = women,
    national = national,
)
