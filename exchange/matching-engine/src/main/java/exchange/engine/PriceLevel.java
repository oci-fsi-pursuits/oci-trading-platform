package exchange.engine;

/**
 * Doubly-linked list of orders at a single price point.
 * FIFO ordering: head is oldest (first to fill), tail is newest.
 * Zero-allocation: uses Order's intrusive prev/next pointers.
 */
public final class PriceLevel {

    final long price;
    long totalQuantity;
    int orderCount;
    Order head;
    Order tail;

    public PriceLevel(long price) {
        this.price = price;
    }

    public void addOrder(Order order) {
        order.prev = tail;
        order.next = null;
        if (tail != null) {
            tail.next = order;
        } else {
            head = order;
        }
        tail = order;
        totalQuantity += order.remaining;
        orderCount++;
    }

    public void removeOrder(Order order) {
        if (order.prev != null) {
            order.prev.next = order.next;
        } else {
            head = order.next;
        }
        if (order.next != null) {
            order.next.prev = order.prev;
        } else {
            tail = order.prev;
        }
        totalQuantity -= order.remaining;
        orderCount--;
        order.prev = null;
        order.next = null;
    }

    public boolean isEmpty() {
        return head == null;
    }
}
