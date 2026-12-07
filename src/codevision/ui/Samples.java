package codevision.ui;

import java.util.*;

/** Built-in example programs (generated from the samples/ folder). */
final class Samples {
    static final Map<String, String> ALL = new LinkedHashMap<>();
    static {
        ALL.put("Recursion - Fibonacci", """
public class Main {
    static int fib(int n) {
        if (n <= 1) return n;
        return fib(n - 1) + fib(n - 2);
    }

    public static void main(String[] args) {
        int n = 5;
        int result = fib(n);
        System.out.println("fib(" + n + ") = " + result);
    }
}
""");
        ALL.put("Sorting - Bubble sort", """
public class Main {
    static void bubbleSort(int[] a) {
        for (int i = 0; i < a.length - 1; i++) {
            for (int j = 0; j < a.length - 1 - i; j++) {
                if (a[j] > a[j + 1]) {
                    int tmp = a[j];
                    a[j] = a[j + 1];
                    a[j + 1] = tmp;
                }
            }
        }
    }

    public static void main(String[] args) {
        int[] data = {5, 2, 9, 1, 3};
        bubbleSort(data);
        System.out.println(java.util.Arrays.toString(data));
    }
}
""");
        ALL.put("Objects - Linked list", """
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
""");
        ALL.put("Tree - Binary search tree", """
public class Main {
    static class TreeNode {
        int key;
        TreeNode left, right;

        TreeNode(int key) {
            this.key = key;
        }
    }

    static TreeNode insert(TreeNode root, int key) {
        if (root == null) return new TreeNode(key);
        if (key < root.key) root.left = insert(root.left, key);
        else root.right = insert(root.right, key);
        return root;
    }

    static void inorder(TreeNode n) {
        if (n == null) return;
        inorder(n.left);
        System.out.print(n.key + " ");
        inorder(n.right);
    }

    public static void main(String[] args) {
        TreeNode root = null;
        int[] keys = {50, 30, 70, 20, 40};
        for (int k : keys) root = insert(root, k);
        inorder(root);
        System.out.println();
    }
}
""");
    }
}
