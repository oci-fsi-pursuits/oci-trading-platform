package exchange.engine;

/**
 * Pre-allocated pool of Order objects. Zero allocation after init.
 * Uses a simple free-list backed by Order.next pointer.
 */
public final class OrderPool {

    private final Order[] orders;
    private Order freeHead;
    private int allocated;

    public OrderPool(int capacity) {
        orders = new Order[capacity];
        for (int i = 0; i < capacity; i++) {
            orders[i] = new Order();
        }
        // Link in reverse so forward references are valid
        for (int i = capacity - 2; i >= 0; i--) {
            orders[i].next = orders[i + 1];
        }
        freeHead = orders[0];
    }

    public Order acquire() {
        if (freeHead == null) {
            return null; // pool exhausted
        }
        Order order = freeHead;
        freeHead = order.next;
        order.next = null;
        allocated++;
        return order;
    }

    public void release(Order order) {
        order.reset();
        order.next = freeHead;
        freeHead = order;
        allocated--;
    }

    public int allocated() {
        return allocated;
    }

    public int capacity() {
        return orders.length;
    }
}
