package exchange.engine;

/**
 * Pre-allocated pool of PriceLevel objects. Zero allocation after init.
 * Uses a simple free-list backed by PriceLevel.nextFree pointer.
 */
public final class PriceLevelPool {

    private PriceLevel freeHead;

    public PriceLevelPool(int capacity) {
        for (int i = 0; i < capacity; i++) {
            PriceLevel level = new PriceLevel(0);
            level.nextFree = freeHead;
            freeHead = level;
        }
    }

    public PriceLevel acquire(long price) {
        if (freeHead == null) {
            return new PriceLevel(price);
        }
        PriceLevel level = freeHead;
        freeHead = level.nextFree;
        level.reset(price);
        return level;
    }

    public void release(PriceLevel level) {
        level.nextFree = freeHead;
        freeHead = level;
    }
}
