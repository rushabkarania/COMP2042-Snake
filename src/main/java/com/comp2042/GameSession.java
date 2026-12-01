package com.comp2042;

import static com.comp2042.PowerUpState.Effect.*;

/** Owns one playable run independently of JavaFX stages, input events and rendering. */
public final class GameSession {
    /** Lifecycle states used by the controller and view. */
    public enum State {
        /** Fresh run waiting to start. */
        READY,
        /** Movement and timers are active. */
        RUNNING,
        /** Run paused with positions preserved. */
        PAUSED,
        /** Life lost; a fresh snake waits for an arrow. */
        RECOVERY,
        /** Run ended; further steps are ignored. */
        OVER
    }

    private static final double NORMAL_SPEED_CAP = 14;
    private static final double RUSH_SPEED_CAP = 17;
    private static final double RUSH_SPEED_BONUS = 3;
    private static final double LATER_SPEED_INCREMENT = 0.5;
    private static final int TRIM_CELLS = 3;
    private static final int FULL_BOARD_BONUS = 25;

    private final Game game;
    private final Obstacle obstacles;
    private final HighScoreStore records;
    private final CoinSequence sequence = new CoinSequence();
    private final PowerUpState effects = new PowerUpState();
    private Snake snake;
    private Coin coin;
    private State state = State.READY;
    private int startingBest;
    private String notice = "A fresh start. Make it a good one.";

    /**
     * Creates a fresh run using default obstacles and persistent high-score storage.
     *
     * @param game score, lives and difficulty model; the board must hold a two-cell snake and a
     *     pickup
     */
    public GameSession(Game game) {
        this(game, new Obstacle(game.getWidth(), game.getHeight()), HighScoreStore.openDefault());
    }

    /**
     * Creates a fresh run with supplied obstacle and record services.
     *
     * @param game score, lives and difficulty model; the board must hold a two-cell snake and a
     *     pickup
     * @param obstacles collision and layout state
     * @param records personal-best storage
     */
    GameSession(Game game, Obstacle obstacles, HighScoreStore records) {
        this.game = game;
        this.obstacles = obstacles;
        this.records = records;
        startingBest = records.best();
        snake = new Snake(game.getWidth(), game.getHeight(), game.isNoBorder(), obstacles);
        coin = new Coin(game.getWidth(), game.getHeight(), snake, obstacles);
    }

    /**
     * Creates a scripted run; the caller supplies mutually consistent occupied cells.
     *
     * @param game score, lives and difficulty model; the board must hold a two-cell snake and a
     *     pickup
     * @param obstacles collision and layout state
     * @param records personal-best storage
     * @param snake initial snake
     * @param coin initial collectible
     */
    GameSession(Game game, Obstacle obstacles, HighScoreStore records, Snake snake, Coin coin) {
        this.game = game;
        this.obstacles = obstacles;
        this.records = records;
        this.snake = snake;
        this.coin = coin;
        startingBest = records.best();
    }

    /**
     * Exposes the session game model.
     *
     * @return live score, lives and settings model
     */
    public Game game() {
        return game;
    }

    /**
     * Exposes the current snake, which may change after recovery.
     *
     * @return current snake model
     */
    public Snake snake() {
        return snake;
    }

    /**
     * Exposes the current collectible.
     *
     * @return current pickup
     */
    public Coin coin() {
        return coin;
    }

    /**
     * Exposes the session obstacle state.
     *
     * @return live layout and collision model
     */
    public Obstacle obstacles() {
        return obstacles;
    }

    /**
     * Exposes the independent effect timers.
     *
     * @return live timer state
     */
    public PowerUpState effects() {
        return effects;
    }

    /**
     * Returns the current lifecycle state.
     *
     * @return current session state
     */
    public State state() {
        return state;
    }

    /**
     * Returns the greater of the stored best and the current score.
     *
     * @return best known score
     */
    public int best() {
        return Math.max(records.best(), game.getScorePoints());
    }

    /**
     * Compares the current score with the best at the start of the run.
     *
     * @return true when this run has exceeded its starting record
     */
    public boolean newRecord() {
        return game.getScorePoints() > startingBest;
    }

    /**
     * Reports whether the last storage operation was available.
     *
     * @return false after a storage access failure
     */
    public boolean savingAvailable() {
        return records.available();
    }

    /**
     * Returns the latest gameplay message.
     *
     * @return notice text for the view
     */
    public String notice() {
        return notice;
    }

    /**
     * Combines base speed, score progression and rush, capped at 14 normally or 17 with rush.
     *
     * @return movement steps per second
     */
    public double speed() {
        double continuing =
                game.level() == 3
                        ? ((game.getScorePoints() - Game.LEVEL_THREE_SCORE)
                                        / Game.LAYOUT_SCORE_INTERVAL)
                                * LATER_SPEED_INCREMENT
                        : 0;
        double progressive =
                Math.min(NORMAL_SPEED_CAP, game.getSpeed() + game.level() - 1 + continuing);
        return Math.min(
                RUSH_SPEED_CAP, progressive + (effects.active(RUSH) ? RUSH_SPEED_BONUS : 0));
    }

    /** Sets the state to RUNNING unless the run is already over. */
    public void resume() {
        if (state != State.OVER) {
            state = State.RUNNING;
        }
    }

    /**
     * Resumes in the requested direction; fresh or recovered snakes are repositioned when needed.
     *
     * @param direction U, D, L or R; a paused snake keeps its existing orientation
     */
    public void resume(char direction) {
        if (state == State.RECOVERY || (state == State.READY && direction != 'L')) {
            try {
                snake.findRespawn(coin.getPos(), direction);
            } catch (IllegalStateException noLane) {
                return;
            }
        }
        resume();
    }

    /** Pauses a running session; other states are unchanged. */
    public void pause() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
        }
    }

    /** Records the current score; storage failures remain available through savingAvailable(). */
    public void save() {
        records.record(game.getScorePoints());
    }

    /**
     * Advances one logical move, resolving collisions, pickups, timers and layout transitions.
     *
     * @param direction U, D, L or R
     * @return true only for a successful pickup; false outside RUNNING or after a fatal step
     */
    public boolean step(char direction) {
        if (state != State.RUNNING) {
            return false;
        }
        snake.ignoreBorders(effects.active(WRAP));
        boolean collected =
                snake.move(direction, coin.getPos(), coin.type() != CoinSequence.Type.SHRINK);
        if (snake.getDead()) {
            recoverAfterCollision();
            return false;
        }

        // A newly collected effect starts at its full duration, not duration minus one.
        effects.tick();
        if (collected) {
            collectPickup();
        }
        // Validate against the replacement pickup as well as the snake's current cells.
        obstacles.advance(snake, coin.getPos(), effects.steps(GAP));
        obstacles.requestLayout(game.getScorePoints(), snake, coin.getPos());
        return collected;
    }

    /** Keeps the score and layout, but clears temporary effects after a fatal move. */
    private void recoverAfterCollision() {
        effects.clear();
        if (game.loseHeart()) {
            snake = new Snake(game.getWidth(), game.getHeight(), game.isNoBorder(), obstacles);
            try {
                snake.findRespawn(coin.getPos());
                state = State.RECOVERY;
                notice = "Your score stays. Your snake gets a fresh start.";
            } catch (IllegalStateException noLane) {
                state = State.OVER;
                notice = "No safe space to respawn.";
                save();
            }
        } else {
            state = State.OVER;
            notice = "A good run. There is always room for one more.";
            save();
        }
    }

    private void collectPickup() {
        int oldLevel = game.level();
        game.addPoints(coin.getPoints());
        switch (coin.type()) {
            case BLUE -> {
                effects.activate(WRAP, PowerUpState.WRAP_STEPS);
                notice = "Wrap active! Travel through the board edges.";
            }
            case RAINBOW -> {
                effects.activate(RUSH, PowerUpState.RUSH_STEPS);
                notice = "Rush! A little faster for 40 steps.";
            }
            case SILVER -> {
                effects.activate(GAP, PowerUpState.GAP_STEPS);
                notice = "Gate open! A two-cell hedge gap for 48 moves.";
            }
            case SHRINK -> {
                int removed = snake.shrink(TRIM_CELLS);
                notice =
                        removed == 0
                                ? "Already at your shortest. +5 points!"
                                : "Room to move! Tail shortened by " + removed + ".";
            }
            case GOLD -> notice = "Golden! +15 points.";
            default -> notice = "+5 points. Keep growing.";
        }
        announceLevel(oldLevel);
        if (Coin.choosePosition(game.getWidth(), game.getHeight(), snake, obstacles).isEmpty()) {
            int beforeBonus = game.level();
            snake.shrink(Math.max(TRIM_CELLS, snake.getBody().size() / 2));
            game.addPoints(FULL_BOARD_BONUS);
            announceLevel(beforeBonus);
            notice = "Garden cleared! +25 bonus and a shorter tail. Keep going.";
        }
        spawnCoin();
    }

    private void announceLevel(int previous) {
        if (game.level() != previous) {
            notice =
                    game.level() == 2
                            ? "Level 2 · Hedge borders. Watch for the outlines."
                            : "Level 3 · New hedge layouts. Plan your route.";
        }
    }

    private void spawnCoin() {
        int width = game.getWidth(), height = game.getHeight();
        CoinSequence.Type type = game.isPowerUp() ? sequence.next() : CoinSequence.Type.RED;
        coin =
                switch (type) {
                    case RED -> new Coin(width, height, snake, obstacles);
                    case GOLD -> new GoldCoin(width, height, snake, obstacles);
                    case BLUE -> new BlueCoin(width, height, snake, obstacles);
                    case SILVER -> new SilverCoin(width, height, snake, obstacles);
                    case RAINBOW -> new RainbowCoin(width, height, snake, obstacles);
                    case SHRINK -> new ShrinkCoin(width, height, snake, obstacles);
                };
    }

    /** Saves the previous run and restores all transient state for a new attempt. */
    public void reset() {
        save();
        startingBest = records.best();
        game.resetScore();
        obstacles.reset();
        effects.clear();
        sequence.reset();
        snake = new Snake(game.getWidth(), game.getHeight(), game.isNoBorder(), obstacles);
        coin = new Coin(game.getWidth(), game.getHeight(), snake, obstacles);
        state = State.READY;
        notice = "A fresh start. Make it a good one.";
    }
}
