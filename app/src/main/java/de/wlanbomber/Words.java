package de.wlanbomber;

import java.util.Random;

/** Begriffe fuer die Malpost: alle in einer halben Minute mit dem Finger zu zeichnen. */
final class Words {
    static final String[] ALL = ("Affe,Ameise,Adler,Biene,Dackel,Dinosaurier,Drache,Eichhörnchen,Elch,Elefant,Ente,Esel,Eule,Fisch,Fledermaus,Flamingo,Frosch,Fuchs,Giraffe,Hai,Hase,Huhn,Igel,Känguru,Kamel,Katze,Krake,Krebs,Krokodil,Kuh,Löwe,"
            + "Marienkäfer,Maus,Maulwurf,Nashorn,Papagei,Pfau,Pferd,Pinguin,Qualle,Raupe,Regenwurm,Schaf,Schildkröte,Schlange,Schmetterling,Schnecke,Schwan,Schwein,Seepferdchen,Seestern,Spinne,Stinktier,Storch,Wal,Zebra,"
            + "Ananas,Apfel,Banane,Birne,Brezel,Brokkoli,Burger,Chili,Croissant,Donut,Ei,Eis am Stiel,Erdbeere,Käse,Karotte,Kirschen,Kuchen,Lutscher,Mais,Melone,Muffin,Pilz,Pizza,Pommes,Popcorn,Spaghetti,Spiegelei,Sushi,Toast,Weintrauben,Zitrone,Zwiebel,Zuckerwatte,"
            + "Anker,Axt,Badewanne,Ball,Batterie,Besen,Bett,Bleistift,Blitzableiter,Brille,Briefkasten,Buch,Bügeleisen,Dose,Eimer,Fahne,Feuerlöscher,Fernseher,Fernglas,Flasche,Gabel,Geschenk,Gießkanne,Gitarre,Glocke,Glühbirne,Hammer,Handschuh,Handy,Hantel,"
            + "Herd,Hose,Hufeisen,Hut,Kaffeetasse,Kaktus,Kamera,Kamm,Kerze,Klavier,Kleiderbügel,Klopapier,Knopf,Koffer,Kompass,Kopfhörer,Krawatte,Krone,Kühlschrank,Lampe,Leiter,Lupe,Magnet,Mausefalle,Mikrofon,Nagel,Pfeife,Pinsel,Pokal,Regenschirm,Ring,Rucksack,"
            + "Sanduhr,Säge,Schaukel,Schere,Schlüssel,Schneekugel,Schubkarre,Schuh,Socke,Sofa,Spiegel,Staubsauger,Stuhl,Taschenlampe,Teekanne,Telefon,Tisch,Toaster,Toilette,Topf,Trommel,Trompete,Uhr,Waage,Wäscheleine,Waschmaschine,Wecker,Windel,Zahnbürste,Zaun,"
            + "Ampel,Achterbahn,Auto,Bagger,Ballon,Brücke,Bus,Burg,Fahrrad,Fallschirm,Feuerwehrauto,Flugzeug,Haus,Heißluftballon,Hubschrauber,Iglu,Kirche,Kran,Leuchtturm,Motorrad,Floß,Pyramide,Rakete,Riesenrad,Roller,Rutsche,Satellit,Segelboot,Skateboard,Sprungbrett,"
            + "Traktor,Tunnel,U-Boot,Windmühle,Wolkenkratzer,Wohnwagen,Zelt,Zug,"
            + "Baum,Berg,Blatt,Blitz,Blume,Erde,Feuer,Insel,Komet,Mond,Palme,Regen,Regenbogen,Schneeflocke,Sonne,Sonnenblume,Stern,Strand,Tannenbaum,Vogelnest,Vulkan,Wasserfall,Welle,Wolke,Wüste,Wirbelsturm,"
            + "Auge,Bart,Fuß,Gehirn,Hand,Herz,Knochen,Lippen,Nase,Ohr,Skelett,Zahn,Zunge,Muskeln,Gänsehaut,Glatze,Zopf,"
            + "Astronaut,Baby,Clown,Engel,Fee,Geist,Hexe,Cowboy,Koch,König,Meerjungfrau,Ninja,Pirat,Polizist,Prinzessin,Ritter,Roboter,Schneemann,Taucher,Teufel,Vampir,Vogelscheuche,Weihnachtsmann,Zauberer,Zahnarzt,Zombie,Zwerg,Einhorn,Gespensterschloss,Mumie,Ufo,Außerirdischer,"
            + "Angeln,Boxen,Duschen,Fußball,Gähnen,Gewitter,Grillen,Jonglieren,Kegeln,Klettern,Küssen,Lagerfeuer,Lesen,Schlafen,Schnarchen,Schwimmen,Seilspringen,Skifahren,Surfen,Tanzen,Tauziehen,Tennis,Weinen,Basketball,Camping,Hochzeit,Geburtstag,Picknick,"
            + "Flaschenpost,Schatzkarte,Labyrinth,Puzzle,Würfel,Spielkarte,Seifenblase,Feuerwerk,Luftschloss,Hängematte,Sandburg,Brennnessel,Notausgang,Steckdose,Nadel im Heuhaufen,Katzenklo,Hundehaufen,Käsefuß,Handtasche,Ohrwurm,Brandblase,Löwenzahn,Bärenfalle,Eselsbrücke,Wasserhahn,Pechvogel,Angsthase,Glückspilz,Bücherwurm").split(",");

    private Words() {}

    /** So viele verschiedene Begriffe. */
    static String[] draw(int many, Random random) {
        String[] out = new String[many];
        for (int i = 0; i < many; i++) {
            boolean fresh;
            do {
                out[i] = ALL[random.nextInt(ALL.length)];
                fresh = true;
                for (int k = 0; k < i; k++) fresh &= !out[k].equals(out[i]);
            } while (!fresh);
        }
        return out;
    }
}
