public class Main {
    static class Node {
        int value;
        Node next;

        Node(int value) {
            this.value = value;
        }
    }

    public static void main(String[] args) {
        Node head = new Node(10);
        head.next = new Node(20);
        head.next.next = new Node(30);
        int sum = 0;
        for (Node cur = head; cur != null; cur = cur.next) {
            sum += cur.value;
        }
        System.out.println("sum = " + sum);
    }
}
