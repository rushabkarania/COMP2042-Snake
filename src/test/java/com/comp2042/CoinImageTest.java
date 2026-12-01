package com.comp2042;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CoinImageTest {
    @Test
    void respawnsReuseDecodedArtworkForEachColour() {
        var obstacles = new Obstacle(20, 20);
        var snake = new Snake(20, 20, false, obstacles);
        var red = new Coin(20, 20, snake, obstacles);
        var gold = new GoldCoin(20, 20, snake, obstacles);
        assertFalse(red.getImage().isError());
        assertSame(red.getImage(), new Coin(20, 20, snake, obstacles).getImage());
        assertSame(gold.getImage(), new GoldCoin(20, 20, snake, obstacles).getImage());
        assertNotSame(red.getImage(), gold.getImage());
    }

    @Test
    void allCollectibleSubclassesInheritTheirDocumentedScores() {
        var obstacles = new Obstacle(20, 20);
        var snake = new Snake(20, 20, false, obstacles);
        java.util.List<Coin> pickups =
                java.util.List.of(
                        new Coin(20, 20, snake, obstacles), new BlueCoin(20, 20, snake, obstacles),
                        new GoldCoin(20, 20, snake, obstacles),
                                new RainbowCoin(20, 20, snake, obstacles),
                        new SilverCoin(20, 20, snake, obstacles),
                                new ShrinkCoin(20, 20, snake, obstacles));

        assertEquals(
                java.util.List.of(5, 5, 15, 5, 5, 5),
                pickups.stream().map(Coin::getPoints).toList());
    }

    @Test
    void snakeSpritesAreSharedAcrossIndependentRequests() {
        for (String part : java.util.List.of("head", "body", "tail")) {
            var image = GardenAssets.snakeImage(part);
            assertFalse(image.isError());
            assertEquals(200, image.getWidth());
            assertSame(image, GardenAssets.snakeImage(part));
        }
    }
}
