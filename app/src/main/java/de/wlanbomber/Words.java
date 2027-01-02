package de.wlanbomber;

import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;

/** Begriffe fuer die Malpost: alle in einer halben Minute mit dem Finger zu zeichnen. */
final class Words {
    static final String[] ALL = ("Affe,Ameise,Adler,Biene,Dackel,Dinosaurier,Drache,Eichhörnchen,Elch,Elefant,Ente,Esel,Eule,Fisch,Fledermaus,Flamingo,Frosch,Fuchs,Giraffe,Hai,Hase,Huhn,Igel,Känguru,Kamel,Katze,Krake,Krebs,"
            + "Krokodil,Kuh,Löwe,Marienkäfer,Maus,Maulwurf,Nashorn,Papagei,Pfau,Pferd,Pinguin,Qualle,Raupe,Regenwurm,Schaf,Schildkröte,Schlange,Schmetterling,Schnecke,Schwan,Schwein,Seepferdchen,Seestern,"
            + "Spinne,Stinktier,Storch,Wal,Zebra,Ananas,Apfel,Banane,Birne,Brezel,Brokkoli,Burger,Chili,Croissant,Donut,Ei,Eis am Stiel,Erdbeere,Käse,Karotte,Kirschen,Kuchen,Lutscher,Mais,Melone,Muffin,"
            + "Pilz,Pizza,Pommes,Popcorn,Spaghetti,Spiegelei,Sushi,Toast,Weintrauben,Zitrone,Zwiebel,Zuckerwatte,Anker,Axt,Badewanne,Ball,Batterie,Besen,Bett,Bleistift,Blitzableiter,Brille,Briefkasten,Buch,"
            + "Bügeleisen,Dose,Eimer,Fahne,Feuerlöscher,Fernseher,Fernglas,Flasche,Gabel,Geschenk,Gießkanne,Gitarre,Glocke,Glühbirne,Hammer,Handschuh,Handy,Hantel,Herd,Hose,Hufeisen,Hut,Kaffeetasse,Kaktus,"
            + "Kamera,Kamm,Kerze,Klavier,Kleiderbügel,Klopapier,Knopf,Koffer,Kompass,Kopfhörer,Krawatte,Krone,Kühlschrank,Lampe,Leiter,Lupe,Magnet,Mausefalle,Mikrofon,Nagel,Pfeife,Pinsel,Pokal,Regenschirm,"
            + "Ring,Rucksack,Sanduhr,Säge,Schaukel,Schere,Schlüssel,Schneekugel,Schubkarre,Schuh,Socke,Sofa,Spiegel,Staubsauger,Stuhl,Taschenlampe,Teekanne,Telefon,Tisch,Toaster,Toilette,Topf,Trommel,"
            + "Trompete,Uhr,Waage,Wäscheleine,Waschmaschine,Wecker,Windel,Zahnbürste,Zaun,Ampel,Achterbahn,Auto,Bagger,Ballon,Brücke,Bus,Burg,Fahrrad,Fallschirm,Feuerwehrauto,Flugzeug,Haus,Heißluftballon,"
            + "Hubschrauber,Iglu,Kirche,Kran,Leuchtturm,Motorrad,Floß,Pyramide,Rakete,Riesenrad,Roller,Rutsche,Satellit,Segelboot,Skateboard,Sprungbrett,Traktor,Tunnel,U-Boot,Windmühle,Wolkenkratzer,"
            + "Wohnwagen,Zelt,Zug,Baum,Berg,Blatt,Blitz,Blume,Erde,Feuer,Insel,Komet,Mond,Palme,Regen,Regenbogen,Schneeflocke,Sonne,Sonnenblume,Stern,Strand,Tannenbaum,Vogelnest,Vulkan,Wasserfall,Welle,"
            + "Wolke,Wüste,Wirbelsturm,Auge,Bart,Fuß,Gehirn,Hand,Herz,Knochen,Lippen,Nase,Ohr,Skelett,Zahn,Zunge,Muskeln,Gänsehaut,Glatze,Zopf,Astronaut,Baby,Clown,Engel,Fee,Geist,Hexe,Cowboy,Koch,König,"
            + "Meerjungfrau,Ninja,Pirat,Polizist,Prinzessin,Ritter,Roboter,Schneemann,Taucher,Teufel,Vampir,Vogelscheuche,Weihnachtsmann,Zauberer,Zahnarzt,Zombie,Zwerg,Einhorn,Gespensterschloss,Mumie,Ufo,"
            + "Außerirdischer,Angeln,Boxen,Duschen,Fußball,Gähnen,Gewitter,Grillen,Jonglieren,Kegeln,Klettern,Küssen,Lagerfeuer,Lesen,Schlafen,Schnarchen,Schwimmen,Seilspringen,Skifahren,Surfen,Tanzen,"
            + "Tauziehen,Tennis,Weinen,Basketball,Camping,Hochzeit,Geburtstag,Picknick,Flaschenpost,Schatzkarte,Labyrinth,Puzzle,Würfel,Spielkarte,Seifenblase,Feuerwerk,Luftschloss,Hängematte,Sandburg,"
            + "Brennnessel,Notausgang,Steckdose,Nadel im Heuhaufen,Katzenklo,Hundehaufen,Käsefuß,Handtasche,Ohrwurm,Brandblase,Löwenzahn,Bärenfalle,Eselsbrücke,Wasserhahn,Pechvogel,Angsthase,Glückspilz,"
            + "Bücherwurm,"
            + "Alligator,Antilope,Bär,Biber,Bison,Blauwal,Büffel,Chamäleon,Dachs,Delfin,Eidechse,Eisbär,Eisvogel,Fasan,Faultier,Feldhamster,Fliege,Floh,Gans,Gecko,Gepard,Glühwürmchen,Goldfisch,Gorilla,"
            + "Grashüpfer,Hahn,Hamster,Heuschrecke,Hirsch,Hirschkäfer,Hornisse,Hummel,Hummer,Hund,Hyäne,Kakadu,Kaninchen,Kaulquappe,Kiwi,Koala,Kobra,Kolibri,Kormoran,Kranich,Kröte,Kuckuck,Küken,Lama,"
            + "Leopard,Libelle,Mammut,Meerschweinchen,Mücke,Möwe,Murmeltier,Muschel,Nilpferd,Orang-Utan,Otter,Panda,Pelikan,Piranha,Pudel,Pony,Rabe,Ratte,Reh,Rentier,Rochen,Salamander,Schimpanse,"
            + "Schwertfisch,Schwertwal,Seehund,Seeigel,Skorpion,Specht,Spatz,Strauß,Taube,Tausendfüßler,Tiger,Tintenfisch,Truthahn,Uhu,Vogel,Walross,Waschbär,Wespe,Wildschwein,Wolf,Wurm,Ziege,Mops,"
            + "Artischocke,Aubergine,Avocado,Blumenkohl,Bohnen,Bonbon,Bratwurst,Brombeere,Brot,Brötchen,Butter,Cocktail,Cola,Cupcake,Currywurst,Döner,Erbsen,Erdnuss,Feige,Fischstäbchen,Fondue,Glückskeks,"
            + "Gurke,Haselnuss,Heidelbeere,Himbeere,Honig,Hotdog,Hühnerbein,Kartoffel,Kastanie,Kaugummi,Keks,Ketchup,Knoblauch,Kokosnuss,Kopfsalat,Kürbis,Lasagne,Lauch,Lebkuchenmann,Limonade,Mandarine,"
            + "Marmelade,Milch,Müsli,Nudelsuppe,Olive,Orange,Paprika,Pfannkuchen,Pfirsich,Pflaume,Radieschen,Raclette,Reis,Salami,Salat,Salzstreuer,Sandwich,Schinken,Schnitzel,Schokolade,Senf,Spargel,"
            + "Spinat,Steak,Strudel,Suppe,Taco,Tee,Tiramisu,Tomate,Torte,Waffel,Wassermelone,Walnuss,Wurst,"
            + "Abfalleimer,Aktenkoffer,Armbanduhr,Aquarium,Babyflasche,Backofen,Badehose,Bademantel,Bademütze,Badeente,Bank,Bilderrahmen,Blumentopf,Blumenstrauß,Blumenvase,Bogen,Bohrmaschine,Boje,Brief,"
            + "Briefmarke,Brotkasten,Brunnen,Büroklammer,Computer,Computermaus,Dartscheibe,Decke,Diamant,Dosenöffner,Dreirad,Drucker,Dusche,Eierbecher,Eieruhr,Einkaufswagen,Einkaufstasche,Eiswürfel,"
            + "Fahrradhelm,Fass,Feder,Federball,Feile,Fenster,Fernbedienung,Feuerzeug,Fingerhut,Fischernetz,Flöte,Föhn,Fotoalbum,Füller,Garderobe,Gartenschlauch,Gartenzwerg,Geige,Geldbeutel,Geldschein,"
            + "Globus,Gong,Grill,Gummistiefel,Gürtel,Haarspange,Hacke,Handtuch,Harfe,Hausschuh,Heizung,Hemd,Hocker,Hochstuhl,Holzbein,Hundeleine,Hundehütte,Jacke,Joystick,Kalender,Kanne,Kartenspiel,"
            + "Käseglocke,Käsereibe,Kette,Kettensäge,Kinderwagen,Kissen,Klebeband,Klebstoff,Klingel,Kleid,Kleiderschrank,Kochlöffel,Kommode,Kontrabass,Korb,Korken,Korkenzieher,Krücke,Kreisel,Krug,"
            + "Kugelschreiber,Kuscheltier,Laptop,Lautsprecher,Lenkrad,Lichtschalter,Lineal,Löffel,Lockenwickler,Luftballon,Luftmatratze,Luftpumpe,Mantel,Maßband,Matratze,Megafon,Messer,Mikroskop,Mikrowelle,"
            + "Mixer,Mülltonne,Mütze,Münze,Nähmaschine,Nagelschere,Nudelholz,Nussknacker,Ofen,Ohrring,Paddel,Paket,Papierflieger,Perlenkette,Pfanne,Pfeil und Bogen,Pflaster,Pinnwand,Pinzette,Pizzaschneider,"
            + "Plattenspieler,Puppe,Puppenhaus,Pullover,Quietscheente,Radiergummi,Radio,Rasenmäher,Rasierer,Rassel,Rechen,Regal,Reißverschluss,Rettungsring,Ritterrüstung,Rollschuh,Rollstuhl,Rührbesen,Sack,"
            + "Sandale,Sattel,Saxofon,Schachbrett,Schal,Schallplatte,Schatztruhe,Schaufel,Schaukelpferd,Schaukelstuhl,Schild,Schirmmütze,Schlafsack,Schleife,Schlitten,Schlittschuh,Schloss,Schnorchel,"
            + "Schnuller,Schnürsenkel,Schraube,Schraubenschlüssel,Schraubenzieher,Schreibtisch,Schublade,Schultüte,Schürze,Schwamm,Schwert,Seife,Seil,Sessel,Sicherheitsnadel,Sieb,Siegertreppchen,"
            + "Sonnenbrille,Sonnenschirm,Sparschwein,Spinnennetz,Spitzer,Spritze,Stecknadel,Stempel,Stiefel,Stoppuhr,Strickmütze,Strohhalm,Strohhut,Strumpf,T-Shirt,Tablet,Tafel,Tacker,Tamburin,Tannenzapfen,"
            + "Tasche,Tastatur,Taucherbrille,Teddybär,Teelöffel,Teller,Teppich,Thermometer,Tischtennisschläger,Toilettenbürste,Treppe,Triangel,Trichter,Truhe,Tube Zahnpasta,Türklinke,Unterhose,Ventilator,"
            + "Verkehrskegel,Vogelkäfig,Vogelhaus,Vorhang,Vorhängeschloss,Wärmflasche,Wanderschuh,Wäscheklammer,Wäschekorb,Wasserpistole,Wasserkocher,Weinglas,Werkzeugkasten,Wippe,Wollknäuel,Xylofon,Zange,"
            + "Zahnstocher,Zauberstab,Zauberhut,Zeitung,Zirkel,Zollstock,Zylinder,"
            + "Anhänger,Autobahn,Bauernhof,Baumhaus,Baustelle,Bohrinsel,Bushaltestelle,Cabrio,Campingplatz,Dorf,Drehleiter,Eiffelturm,Einrad,Eisenbahnschranke,Fabrik,Fähre,Fahrstuhl,Fernsehturm,Feuerwache,"
            + "Flughafen,Fußballstadion,Garage,Gartenhaus,Gefängnis,Geisterhaus,Gewächshaus,Gondel,Großstadt,Güterzug,Hafen,Hallenbad,Hochhaus,Hochsitz,Holzhütte,Jacht,Kanu,Karussell,Kino,Kiosk,Kirchturm,"
            + "Klettergerüst,Krankenhaus,Krankenwagen,Kreisverkehr,Kreuzfahrtschiff,Lastwagen,Limousine,Lokomotive,Marktstand,Minigolf,Mähdrescher,Müllwagen,Museum,Parkplatz,Piratenschiff,Polizeiauto,"
            + "Propeller,Rennauto,Rettungshubschrauber,Ruderboot,Ruine,Sandkasten,Schneemobil,Schneepflug,Schule,Schwebebahn,Schwimmbad,Segelflugzeug,Seilbahn,Skilift,Sportplatz,Stall,Staudamm,Strandkorb,"
            + "Straßenbahn,Straßenlaterne,Supermarkt,Tankstelle,Taxi,Tempel,Trampolin,Tresor,Verkehrsschild,Wasserrutsche,Wasserturm,Zebrastreifen,Zeppelin,Zirkuszelt,Zoo,"
            + "Abendrot,Ahornblatt,Ast,Bach,Baumstumpf,Bergspitze,Blumenwiese,Distel,Dornen,Dschungel,Düne,Efeu,Eiszapfen,Erdbeben,Eisberg,Fußabdruck,Felsen,Fluss,Galaxie,Gänseblümchen,Gletscher,Hagel,"
            + "Halbmond,Herbst,Höhle,Kleeblatt,Koralle,Krater,Lavendel,Lawine,Maulwurfshügel,Meer,Milchstraße,Moos,Nebel,Nordpol,Oase,Pfütze,Pusteblume,Quelle,Rose,Saturn,Schatten,Schilf,Schneeball,Seerose,"
            + "Sonnenaufgang,Sonnenfinsternis,Sonnenuntergang,Sternschnuppe,Sumpf,Tornado,Treibsand,Tropfen,Tulpe,Überschwemmung,Wald,Weinberg,Weltkugel,Windrad,Wurzel,"
            + "Arm,Bauch,Bauchnabel,Bein,Bizeps,Daumen,Dreitagebart,Ellbogen,Faust,Fingernagel,Gebiss,Grübchen,Haare,Kinn,Knie,Locken,Muskelkater,Ohrläppchen,Pickel,Rücken,Schnurrbart,Sommersprossen,"
            + "Sonnenbrand,Totenkopf,Träne,Wimpern,Zeh,Zahnlücke,Zahnspange,"
            + "Arzt,Bäcker,Ballerina,Barkeeper,Bauarbeiter,Bauer,Bergsteiger,Braut,Briefträger,Butler,Cheerleader,Dieb,Dirigent,Detektiv,Dracula,Feuerwehrmann,Fischer,Friseur,Gärtner,Gespenst,Höhlenmensch,"
            + "Jäger,Jongleur,Kapitän,Kellner,Kobold,Königin,Krankenschwester,Lehrer,Maler,Matrose,Mechaniker,Mönch,Nikolaus,Nonne,Oma,Opa,Osterhase,Pfarrer,Pilot,Prinz,Rapper,Reiter,Richter,Riese,Rockstar,"
            + "Samurai,Sänger,Schaffner,Schiedsrichter,Schornsteinfeger,Seiltänzer,Sumoringer,Surfer,Tänzerin,Torwart,Tourist,Wikinger,Yeti,Zentaur,Zyklop,Drachentöter,Froschkönig,Rotkäppchen,Aschenputtel,"
            + "Rapunzel,Schneewittchen,Frau Holle,Sandmann,Werwolf,Zahnfee,"
            + "Armdrücken,Aufwachen,Ausrutschen,Backen,Baden,Bauchtanz,Baum fällen,Blumen gießen,Bogenschießen,Bowling,Bügeln,Bungee-Jumping,Curling,Drachensteigen,Eishockey,Eislaufen,Fallen,Fangen spielen,"
            + "Fechten,Fliegen,Fotografieren,Gassi gehen,Gewichtheben,Golf,Hände waschen,Handstand,Haare schneiden,Hochsprung,Hüpfen,Hula-Hoop,Judo,Karate,Karaoke,Kitzeln,Kochen,Kopfball,Kopfstand,Kuscheln,"
            + "Lachen,Liegestütze,Malen,Marathon,Melken,Meditieren,Nasebohren,Niesen,Purzelbaum,Putzen,Radfahren,Rasen mähen,Reiten,Rodeln,Rolltreppe,Rudern,Rülpsen,Schach,Schmusen,Schneeballschlacht,"
            + "Schneeschaufeln,Schwitzen,Segeln,Selfie,Singen,Spagat,Stabhochsprung,Stolpern,Stricken,Tauchen,Telefonieren,Tischfußball,Tischtennis,Topfschlagen,Trampen,Verstecken,Volleyball,Wandern,"
            + "Weitsprung,Yoga,Zähne putzen,Zaubern,Zelten,"
            + "Adventskalender,Christbaumkugel,Feuerwerksrakete,Geburtstagstorte,Hochzeitstorte,Kamin,Karneval,Konfetti,Kranz,Kürbisgesicht,Laterne,Maske,Osterei,Osternest,Party,Rentierschlitten,"
            + "Schneelandschaft,Silvester,Taufe,Urlaub,Verlobungsring,Weihnachtsstern,Zirkus,Strandurlaub,Flitterwochen,Kindergeburtstag,Discokugel,Jahrmarkt,Lotto,Poker,Domino,Memory,Schatzsuche,Tauchgang,"
            + "Sauna,Whirlpool,Warteschlange,Stau,Flohmarkt,Konzert,Theater,"
            + "Affentheater,Ameisenhaufen,Angeber,Armleuchter,Augapfel,Bananenschale,Bandsalat,Bärenhunger,Blindenhund,Blutegel,Brillenschlange,Bücherregal,Dickschädel,Donnerwetter,Drahtesel,Eierkopf,"
            + "Elefantenrüssel,Eselsohr,Faulpelz,Fernweh,Feuerball,Fischgräte,Fleischwolf,Fliegenpilz,Fliegenklatsche,Flugangst,Frechdachs,Frühlingsrolle,Geistesblitz,Geizhals,Giftzwerg,Glasauge,"
            + "Gummibärchen,Hahnenkamm,Hamsterrad,Handschellen,Hexenbesen,Hexenhaus,Hosenträger,Hühnerauge,Kaffeeklatsch,Kamelhöcker,Katerfrühstück,Katzenauge,Katzensprung,Käseigel,Kettenkarussell,"
            + "Kloschüssel,Knallbonbon,Kopfkissen,Kronleuchter,Kuhfladen,Kuckucksuhr,Langschläfer,Leseratte,Lampenfieber,Liebesbrief,Luftgitarre,Mäuseloch,Marionette,Maulkorb,Mondlandung,Mückenstich,"
            + "Nachttopf,Naschkatze,Nasenbluten,Ohrfeige,Papiertiger,Partyhut,Pantoffelheld,Pferdeschwanz,Pferdeapfel,Plumpsklo,Regenwald,Riesenkrake,Rosinenbrot,Saftpresse,Schneckenhaus,Schlafmütze,"
            + "Schlangenbeschwörer,Schleudersitz,Schlüsselbund,Schlüsselloch,Schmierfink,Schnapsidee,Schneckenrennen,Schneebrille,Schnitzeljagd,Schokohase,Schraubstock,Seemannsgarn,Seeschlange,Seeungeheuer,"
            + "Sitzsack,Sonnencreme,Spaßvogel,Spiegelbild,Stinkbombe,Streithahn,Stubenfliege,Tellerwäscher,Tintenklecks,Toilettenpapier,Tollpatsch,Traumfänger,Voodoopuppe,Vogelschiss,Wackelpudding,"
            + "Warmduscher,Wasserbombe,Wasserfloh,Wasserhose,Wolkenschloss,Wunderlampe,Wünschelrute,Zeitbombe,Zeitmaschine,Zankapfel,Zimtstern,Zitronenfalter,Zungenbrecher,Zwickmühle,"
            + "Banküberfall,Fliegender Teppich,Goldbarren,Hufeisenwurf,Kokosnusspalme,Kometeneinschlag,Labor,Landkarte,Lippenstift,Mondauto,Parfüm,Planet,Raumschiff,Raumstation,Schachmatt,Schädel,Sphinx,"
            + "Totempfahl,Trojanisches Pferd,Vogelspinne,Wegweiser,Wetterfrosch,Wilder Westen,Wurfstern,Zauberkessel,Zaubertrank,Ziegelmauer,Zugbrücke,"
            + "Alphorn,Alphütte,Cervelat,Edelweiß,Jodeln,Kuhglocke,Matterhorn,Murmelbahn,Sackmesser,Schokoladenbrunnen,Schwingfest,Skihütte,Steinbock,Taschenmesser,Käsefondue,Bernhardiner,Maikäfer,"
            + "Gummiboot,Schneeschuh,"
            + "Zitronenpresse,Hund mit Hut,Katze im Sack,Kuh auf dem Eis,Elefant im Porzellan,Fisch ohne Wasser,Schwein mit Flügeln,Pinguin am Strand,Bär auf Skiern,Maus im Käse,Oma auf dem Motorrad,"
            + "Haare in der Suppe,Hase im Zylinder,Affe auf dem Baum,Wolf im Schafspelz,Frosch im Hals,Floh im Ohr,Nilpferd im Tutu,Huhn mit Zähnen,Giraffe im Aufzug,Schnecke mit Turbo,Dino auf Rollschuhen,"
            + "Hai in der Badewanne,Vampir beim Zahnarzt,Einhorn auf dem Klo,Ufo über Kuhweide,Pirat mit Holzbein,Schaf auf Trampolin,Krokodil als Handtasche,Regen im Urlaub").split(",");

    private Words() {}

    /** So viele Begriffe muessen vergehen, bis einer wiederkommen darf. */
    static final int REST = 600;
    /** Auf diesem Geraet zuletzt ausgegebene, der aelteste zuerst. */
    private static final Set<String> USED = new LinkedHashSet<>();

    /** So viele verschiedene Begriffe, und keinen, der erst kuerzlich dran war. */
    static synchronized String[] draw(int many, Random random) {
        String[] out = new String[many];
        for (int i = 0; i < many; i++) {
            do out[i] = ALL[random.nextInt(ALL.length)]; while (!USED.add(out[i]));
            if (USED.size() > REST) USED.remove(USED.iterator().next());
        }
        return out;
    }
}
