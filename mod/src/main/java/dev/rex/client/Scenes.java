package dev.rex.client;

/** Little animated films. Everything is drawn from the time, so any moment can be shown at any size. */
final class Scenes {
    interface Scene { void paint(Canvas c, double t); }

    record Show(String name, String about, String[] episodes, String[] lines, Scene scene) { }

    static final Show[] SHOWS = {
            new Show("Creeper & Kevin", "A creeper falls in love. It ends how you think.", new String[]{"Hiss Me", "Boom Goes My Heart", "The Crater"},
                    new String[]{"Kevin... I have to tell you something.", "Sssssss.", "Don't say it. I feel it too.", "*emotional fuse noises*", "We will always have the crater."}, Scenes::romance),
            new Show("Minecart Drift", "Family is everything. Also rails.", new String[]{"Powered", "Powered 2: More Powered", "Off The Rails"},
                    new String[]{"I live my life one rail at a time.", "That's not a corner. That's destiny.", "The cart. It's... it's still accelerating.", "Who put a chicken in my cart?"}, Scenes::cart),
            new Show("The Great Smelt-Off", "Twelve furnaces. One potato.", new String[]{"Potato Week", "Charcoal Week", "The Soggy Bucket"},
                    new String[]{"You have ten seconds of game time.", "It's raw in the middle. It's a rock, Steve.", "That is a very good potato.", "I put my soul in this. Soul sand, actually."}, Scenes::kitchen),
            new Show("Pigs In Space", "One small oink.", new String[]{"Launch", "Zero Mud", "Houston, We Have Bacon"},
                    new String[]{"Oink control, we are go.", "There is no mud up here.", "Is that... the End?", "Tell my carrot I love her."}, Scenes::space),
            new Show("CSI: Villager", "Someone took the bell.", new String[]{"Hmm", "Hmm?", "HMM!"},
                    new String[]{"Hmm.", "Hrmm. Hmm hmm.", "*puts on sunglasses* Hmm.", "24 wheat? For THIS information?"}, Scenes::detective),
            new Show("Fish", "It's a fish. 4 hours.", new String[]{"Fish", "Fish, Continued", "Fish: The Reckoning"},
                    new String[]{"...", "blub", "...", "(fish looks at you)", "He knows."}, Scenes::fish)};

    static final String[] CAPTIONS = {
            "POV: you dug straight down", "I survived 100 days in a dirt hole and learned nothing", "this cow is richer than you",
            "wait for it... wait for it... it's a sheep", "5 redstone hacks that will ruin your friendships", "he was a boy. she was a creeper.",
            "nobody: / my villager: that'll be 38 emeralds", "rating every block (stone wins)", "day 412 of asking for my dog back",
            "the FPS police are looking for this man", "satisfying slime cutting to ignore homework to", "my horse has 9 IQ and it shows",
            "I put a bed in the Nether for my ex", "tutorial: how to lose diamonds in 3 seconds", "when the fuse is shorter than your patience"};
    static final Scene[] SCROLL = {Scenes::runner, Scenes::slime, Scenes::fish, Scenes::cart, Scenes::sand, Scenes::space, Scenes::romance, Scenes::kitchen, Scenes::detective, Scenes::press};

    private Scenes() { }

    private static double saw(double t, double p) { return (t % p) / p; }
    private static double rnd(int n) { double v = Math.sin(n * 127.1 + 3.7) * 43758.5453; return v - Math.floor(v); }

    static void creeper(Canvas c, double x, double y, int s, boolean blush) {
        c.fill(x, y, 8 * s, 8 * s, 0x4FA83D);
        c.fill(x + s, y + s, 3 * s, s, 0x67C452);
        c.fill(x + 5 * s, y + 5 * s, 2 * s, s, 0x3D8A2E);
        c.fill(x + s, y + 2 * s, 2 * s, 2 * s, 0x101810);
        c.fill(x + 5 * s, y + 2 * s, 2 * s, 2 * s, 0x101810);
        c.fill(x + 3 * s, y + 4 * s, 2 * s, 3 * s, 0x101810);
        c.fill(x + 2 * s, y + 5 * s, s, 2 * s, 0x101810);
        c.fill(x + 5 * s, y + 5 * s, s, 2 * s, 0x101810);
        c.fill(x + 2 * s, y + 8 * s, 4 * s, 9 * s, 0x459936);
        c.fill(x + s, y + 17 * s, 6 * s, 3 * s, 0x3A7F2D);
        if (blush) {
            c.fill(x, y + 4 * s, s, s, 0xF07A8A);
            c.fill(x + 7 * s, y + 4 * s, s, s, 0xF07A8A);
        }
    }

    private static void heart(Canvas c, double x, double y, int s) {
        c.sprite(x, y, s, false, "r", new int[]{0xFF4D6A}, " r r ", "rrrrr", "rrrrr", " rrr ", "  r  ");
    }

    static void romance(Canvas c, double t) {
        int g = c.h * 3 / 4;
        c.sky(0, g, 0x5B3A8C, 0xFF9E7A);
        c.disc(c.w * .5, g - 4, c.h * .2, 0xFFE3A0);
        c.fill(0, g, c.w, c.h - g, 0x4C8A3A);
        for (int i = 0; i < c.w; i += 5) c.fill(i, g + rnd(i) * 4, 2, 2, 0x66A84E);
        double k = t % 14, near = Math.min(1, k / 7);
        int s = Math.max(1, c.h / 40);
        double gapX = c.w * .30 * (1 - near) + 5 * s, bob = Math.abs(Math.sin(t * 5)) * (near < 1 ? s : 0);
        boolean fuse = k > 9 && (int) (k * 8) % 2 == 0;
        creeper(c, c.w / 2.0 - gapX - 4 * s, g - 18 * s - bob, s, true);
        creeper(c, c.w / 2.0 + gapX - 4 * s, g - 18 * s - bob, s, true);
        if (fuse) c.blend(0, 0, c.w, c.h, 0xFFFFFF, .22f);
        for (int i = 0; i < 6; i++) if (near >= 1) heart(c, c.w / 2.0 - 10 + rnd(i) * 20, g - 20 * s - saw(t + rnd(i + 9) * 3, 3) * c.h * .4, 1);
        if (k > 12) {
            double r = (k - 12) * c.w * .7;
            c.disc(c.w / 2.0, g - 8, r, 0xFFF3C4);
            c.disc(c.w / 2.0, g - 8, r * .8, 0xFFB347);
            c.disc(c.w / 2.0, g - 8, r * .5, 0x6B4A3A);
        }
    }

    static void cart(Canvas c, double t) {
        int g = c.h * 7 / 10;
        c.sky(0, g, 0x122047, 0xF07850);
        for (int i = 0; i < 14; i++) {
            double x = c.w - ((t * 14 + i * 23) % (c.w + 46)) + 6;
            double hh = 8 + rnd(i) * c.h * .3;
            c.fill(x, g - hh, 18, hh, 0x1B1F3A);
            for (int j = 0; j < hh - 4; j += 4) if (rnd(i * 31 + j) > .4) c.fill(x + 3 + (j % 8), g - hh + 2 + j, 2, 2, 0xFFD36B);
        }
        c.fill(0, g, c.w, c.h - g, 0x3A3036);
        for (int i = 0; i < c.w / 6 + 2; i++) c.fill(i * 6 - (t * 90 % 6), g + 9, 3, 3, 0x8A6844);
        c.fill(0, g + 8, c.w, 1, 0xC9CDD4);
        double x = c.w * .4 + Math.sin(t * 1.3) * c.w * .15, y = g - 4 + Math.sin(t * 17) * .8;
        for (int i = 0; i < 7; i++) c.blend(x - 6 - i * 5 - rnd((int) (t * 20) + i) * 4, y + 3 + rnd(i + (int) (t * 9)) * 7, 4, 1, 0xFFC46B, .8f);
        c.fill(x, y, 20, 10, 0x8E949C);
        c.fill(x + 2, y + 2, 16, 3, 0x5D636B);
        c.fill(x + 6, y - 9, 8, 9, 0xD8A07A);
        c.fill(x + 6, y - 10, 8, 3, 0x4A2E1C);
        c.fill(x + 10, y - 6, 4, 2, 0x111111);
        c.fill(x + 3, y + 10, 4, 3, 0x33363B);
        c.fill(x + 13, y + 10, 4, 3, 0x33363B);
        if (t % 9 > 6) c.sprite(x - 1, y - 9, 1, false, "wyr", new int[]{0xFFFFFF, 0xF2B233, 0xD03A3A}, " ww ", " wwyy", " wrr ", "wwww ", "wwww ");
    }

    static void kitchen(Canvas c, double t) {
        c.clear(0xE9D9BE);
        for (int i = 0; i < c.w; i += 12) c.fill(i, 0, 1, c.h * .6, 0xDCC8A6);
        int g = c.h * 6 / 10;
        c.fill(0, g, c.w, c.h - g, 0xA9794B);
        c.fill(0, g, c.w, 2, 0xC79661);
        int s = Math.max(1, c.h / 36);
        double fx = c.w * .5 - 8 * s;
        c.fill(fx, g - 14 * s, 16 * s, 16 * s, 0x7E7E7E);
        c.fill(fx + s, g - 13 * s, 14 * s, 3 * s, 0x6A6A6A);
        c.fill(fx + 3 * s, g - 7 * s, 10 * s, 7 * s, 0x1C1C1C);
        for (int i = 0; i < 5; i++) {
            double f = (2 + 3 * Math.abs(Math.sin(t * 7 + i * 1.9))) * s;
            c.fill(fx + (3 + i * 2) * s, g - f, 2 * s, f, i % 2 == 0 ? 0xFF8A1E : 0xFFD23F);
        }
        double p = g - 18 * s - Math.abs(Math.sin(t * 3)) * 6 * s;
        c.sprite(c.w * .5 - 3 * s, p, s, false, "bd", new int[]{0xD9A441, 0xA87324}, " bbbb ", "bbdbbb", "bbbbdb", " bbbb ");
        for (int i = 0; i < 4; i++) c.blend(c.w * .5 - 8 + i * 5 + Math.sin(t * 2 + i) * 2, p - 4 - saw(t + i * .4, 1.6) * 14, 2, 3, 0xFFFFFF, .5f);
        face(c, c.w * .14, g - 15 * s, s, 0xC89070, Math.sin(t * 6) > 0);
        face(c, c.w * .86 - 8 * s, g - 15 * s, s, 0xB5785A, Math.sin(t * 5 + 1) > .3);
    }

    /** A villager-ish head that talks. */
    private static void face(Canvas c, double x, double y, int s, int skin, boolean talk) {
        c.fill(x, y, 8 * s, 10 * s, skin);
        c.fill(x + s, y + 3 * s, 6 * s, s, 0x4B3222);
        c.fill(x + s, y + 4 * s, 2 * s, s, 0xF4F4F4);
        c.fill(x + 5 * s, y + 4 * s, 2 * s, s, 0xF4F4F4);
        c.fill(x + 2 * s, y + 4 * s, s, s, 0x2E8B3D);
        c.fill(x + 5 * s, y + 4 * s, s, s, 0x2E8B3D);
        c.fill(x + 3 * s, y + 5 * s, 2 * s, 4 * s, Ui.mix(skin | 0xFF000000, 0xFF5A3020, .35f));
        if (talk) c.fill(x + 2 * s, y + 9 * s, 4 * s, s, 0x401818);
        c.fill(x - s, y + 10 * s, 10 * s, 8 * s, 0x5B4436);
    }

    static void space(Canvas c, double t) {
        c.clear(0x07060F);
        for (int i = 0; i < 60; i++) {
            double x = c.w - ((t * (4 + rnd(i) * 26) + rnd(i + 70) * c.w) % c.w);
            c.fill(x, rnd(i + 200) * c.h, 1, 1, rnd(i) > .6 ? 0xFFFFFF : 0x7F86B5);
        }
        double r = c.h * .55;
        c.disc(c.w * .9, c.h * 1.15, r, 0x3F7BD0);
        c.disc(c.w * .84, c.h * .98, r * .3, 0x57A84A);
        double a = Math.sin(t * .7) * .3, x = c.w * .42 + Math.sin(t * .5) * 8, y = c.h * .42 + Math.cos(t * .8) * 5;
        int s = Math.max(1, c.h / 36);
        c.disc(x + 5 * s, y + 4 * s, 9 * s, 0x2B3A55);
        c.fill(x, y, 10 * s, 8 * s, 0xF2A4AC);
        c.fill(x + s, y + 2 * s, 2 * s, 2 * s, 0xFFFFFF);
        c.fill(x + 7 * s, y + 2 * s, 2 * s, 2 * s, 0xFFFFFF);
        c.fill(x + 2 * s + (a > 0 ? 0 : -s), y + 2 * s, s, 2 * s, 0x111111);
        c.fill(x + 7 * s + (a > 0 ? s : 0), y + 2 * s, s, 2 * s, 0x111111);
        c.fill(x + 3 * s, y + 4 * s, 4 * s, 3 * s, 0xDB7480);
        c.fill(x + 3 * s, y + 5 * s, s, s, 0x7A3038);
        c.fill(x + 6 * s, y + 5 * s, s, s, 0x7A3038);
        c.fill(x - 2 * s, y + 12 * s, 14 * s, 7 * s, 0xE6E8EE);
        c.fill(x + 3 * s, y + 14 * s, 4 * s, 2 * s, 0xFF5A4F);
        for (int i = 0; i < 5; i++) c.fill(x + (rnd(i + (int) (t * 12)) * 10) * s, y + (19 + rnd(i + (int) (t * 15)) * 6) * s, s, 2 * s, i % 2 == 0 ? 0xFFB03A : 0xFF6A2B);
    }

    static void detective(Canvas c, double t) {
        c.sky(0, c.h, 0x141826, 0x2B3247);
        for (int i = 0; i < 40; i++) c.blend(rnd(i) * c.w, (t * 90 + rnd(i + 50) * c.h) % c.h, 1, 4, 0x9FB4D8, .5f);
        int g = c.h * 8 / 10;
        c.fill(0, g, c.w, c.h - g, 0x20242F);
        c.fill(c.w * .8, g - c.h * .5, 2, c.h * .5, 0x3B3F4C);
        c.disc(c.w * .8 + 1, g - c.h * .5, 3, 0xFFE9A8);
        c.blend(c.w * .8 - 10, g - c.h * .5, 22, c.h * .5, 0xFFE9A8, .12f);
        int s = Math.max(1, c.h / 30);
        double x = c.w * .4 - 4 * s, y = g - 17 * s;
        face(c, x, y, s, 0xBE8B6A, t % 4 < 1);
        double drop = Math.min(1, Math.max(0, (t % 8) - 4) / .5);
        c.fill(x + s, y + (-8 + 12 * drop) * s, 6 * s, 2 * s, 0x0A0A0C);
        c.fill(x - s, y - 2 * s, 10 * s, 2 * s, 0x3A2A1E);
        c.fill(x + s, y - 5 * s, 6 * s, 3 * s, 0x3A2A1E);
        c.fill(c.w * .62, g + 2, 7, 1, 0xF0F0F0);
        c.fill(c.w * .62 + 3, g - 1, 1, 6, 0xF0F0F0);
    }

    static void fish(Canvas c, double t) {
        c.sky(0, c.h, 0x1D6FA8, 0x0A2F55);
        for (int i = 0; i < 6; i++) for (int j = 0; j < 9; j++) c.fill(6 + i * c.w / 6.0 + Math.sin(t * 1.4 + j * .6 + i) * 2, c.h - 3 - j * 3, 2, 3, 0x2F8F4E);
        c.fill(0, c.h - 3, c.w, 3, 0xD9C58A);
        double x = c.w / 2.0 - 11 + Math.sin(t * .5) * c.w * .25, y = c.h * .42 + Math.sin(t * 1.1) * 4;
        boolean left = Math.cos(t * .5) < 0;
        c.sprite(x, y, 2, left, "owkb", new int[]{0xF07A2A, 0xFFFFFF, 0x101010, 0xC4551A},
                "   ooo     ", "b oowooo   ", "bboowoowwo ", "bboowoowko ", "bboowoooooo", "b oowooo   ", "   bbb     ");
        for (int i = 0; i < 7; i++) c.disc(c.w * rnd(i) + Math.sin(t * 2 + i) * 2, c.h - saw(t + rnd(i + 30) * 5, 5) * c.h, 1 + rnd(i) * 1.3, 0xA9DDF5);
    }

    static void slime(Canvas c, double t) {
        c.clear(0xF4E6F2);
        int row = Math.max(6, c.h / 9);
        double knife = saw(t, 2.4);
        for (int i = 0; i < 9; i++) for (int j = 0; j < c.w / row + 1; j++) {
            int hue = java.awt.Color.HSBtoRGB((float) (i * .11 + j * .05 + Math.floor(t / 2.4) * .13), .5f, .95f);
            double cut = j < (int) (knife * (c.w / row + 2)) ? Math.min(row * .8, (knife * (c.w / row + 2) - j) * 2) : 0;
            c.fill(j * row + 1, i * row + cut * .3 + 1, row - 2, row - 2, hue);
            c.fill(j * row + 2, i * row + cut * .3 + 2, row / 3.0, 1, 0xFFFFFF);
        }
        double x = knife * (c.w + 2 * row) - row;
        c.fill(x, 0, 3, c.h, 0xDDE2EA);
        c.fill(x + 2, 0, 1, c.h, 0x9AA3B0);
    }

    static void press(Canvas c, double t) {
        c.clear(0x23262D);
        double p = saw(t, 4), down = p < .5 ? p * 2 : p < .7 ? 1 : 1 - (p - .7) / .3;
        int n = (int) (t / 4) % 4, mid = c.w / 2, g = c.h * 8 / 10;
        double y = c.h * .12 + down * (g - c.h * .12 - 10);
        c.fill(mid - 3, 0, 6, y, 0x9BA3AF);
        c.fill(mid - 16, y, 32, 8, 0xE0B02C);
        c.fill(mid - 20, g, 40, 6, 0x6D7480);
        double squash = Math.max(3, Math.min(14, g - y - 8));
        int[] col = {0x6EC5FF, 0x5CCB52, 0xF2A4AC, 0xF5D142};
        double wide = 14 + (14 - squash) * 1.5;
        c.fill(mid - wide / 2, g - squash, wide, squash, col[n]);
        c.fill(mid - wide / 2 + 1, g - squash + 1, wide / 3, 1, 0xFFFFFF);
        if (squash < 6) for (int i = 0; i < 12; i++) c.fill(mid + (rnd(i) - .5) * 60 * (p - .3), g - rnd(i + 20) * 18, 2, 2, col[n]);
    }

    static void sand(Canvas c, double t) {
        c.clear(0x1B1E26);
        double k = saw(t, 12);
        for (int i = 0; i < c.w; i++) {
            double pile = k * c.h * .75 * Math.exp(-Math.pow((i - c.w / 2.0) / (c.w * (.12 + k * .3)), 2));
            for (int j = 0; j < pile; j++) c.fill(i, c.h - 1 - j, 1, 1, java.awt.Color.HSBtoRGB((float) (j / (double) c.h * 1.4 + Math.floor(t / 12) * .3), .55f, .95f - (float) rnd(i * 7 + j) * .12f));
        }
        for (int i = 0; i < 40; i++) c.fill(c.w / 2.0 + (rnd(i) - .5) * 5, (t * 120 + rnd(i + 40) * c.h) % c.h, 1, 1, java.awt.Color.HSBtoRGB((float) (k * 1.05), .5f, 1));
    }

    /** An endless runner that plays itself. */
    static void runner(Canvas c, double t) {
        int hz = c.h * 3 / 10;
        c.sky(0, hz, 0x3EA0E8, 0xCDEBFA);
        for (int i = 0; i < 8; i++) {
            double x = (i * 17 + t * 2) % (c.w + 20) - 10;
            c.fill(x, hz - 5 - rnd(i) * 9, 9, 16, i % 2 == 0 ? 0xD98C5F : 0x8FA7C9);
        }
        double v = t * 1.6;
        for (int y = hz; y < c.h; y++) {
            double z = 1.0 / ((y - hz + 1.0) / (c.h - hz)), half = c.w * .46 / z + 1;
            boolean stripe = (int) Math.floor(z * 2 + v * 4) % 2 == 0;
            c.fill(0, y, c.w, 1, stripe ? 0x5FB84F : 0x55A946);
            c.fill(c.w / 2.0 - half, y, half * 2, 1, stripe ? 0x7D6A5B : 0x736153);
            for (int l = -1; l <= 1; l++) for (int side = -1; side <= 1; side += 2)
                c.fill(c.w / 2.0 + (l * .62 + side * .16) * half, y, Math.max(1, 1.5 / z), 1, 0xD7DCE3);
        }
        double beat = t / 1.4;
        for (int n = 5; n >= 0; n--) {
            int id = (int) Math.floor(beat) + n;
            double dist = id + 1 - beat, z = Math.max(.35, dist * 1.6);
            if (dist < .05) continue;
            int safe = lane(id);
            for (int l = -1; l <= 1; l++) {
                double s = 1 / z, half = c.w * .46 * s + 1, cx = c.w / 2.0 + l * .62 * half, base = hz + (c.h - hz) * Math.min(1.2, s * .8);
                double tw = half * .5, th = half * .85;
                if (l == safe) {
                    for (int k = 0; k < 2; k++) c.disc(cx, base - th * .3 - k * 3 * s, Math.max(1, 3 * s), 0xFFD23F);
                } else if (rnd(id * 3 + l) > .25) {
                    int col = rnd(id * 5 + l) > .5 ? 0xD0453A : 0x3D6FD0;
                    c.fill(cx - tw / 2, base - th, tw, th, col);
                    c.fill(cx - tw * .36, base - th * .88, tw * .72, th * .35, 0xBFE6F5);
                    c.fill(cx - tw / 2, base - th * .22, tw, th * .1, 0xF2E9DA);
                }
            }
        }
        int now = lane((int) Math.floor(beat)), next = lane((int) Math.floor(beat) + 1);
        double f = beat - Math.floor(beat), m = Math.min(1, Math.max(0, f * 3 - .3)), l = now + (next - now) * m;
        double jump = m > 0 && m < 1 ? Math.sin(m * Math.PI) * 5 : 0, x = c.w / 2.0 + l * .62 * c.w * .33, y = c.h * .80 - jump;
        int s = Math.max(1, c.w / 30);
        double leg = Math.sin(t * 16) * 2 * s;
        c.blend(x - 4 * s, c.h * .80 + 9 * s, 8 * s, s, 0x000000, .35f);
        c.fill(x - 2.5 * s, y - 6 * s, 5 * s, 5 * s, 0x5A3A22);
        c.fill(x - 3 * s, y - s, 6 * s, 6 * s, 0x2BB3B8);
        c.fill(x - 4 * s, y - s + leg * .3, s, 5 * s, 0xD8A07A);
        c.fill(x + 3 * s, y - s - leg * .3, s, 5 * s, 0xD8A07A);
        c.fill(x - 2.5 * s, y + 5 * s, 2 * s, 4 * s + leg * .5, 0x39408F);
        c.fill(x + .5 * s, y + 5 * s, 2 * s, 4 * s - leg * .5, 0x39408F);
    }

    private static int lane(int id) { return (int) (rnd(id) * 3) - 1; }
}
