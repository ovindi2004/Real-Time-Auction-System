package auction.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Scanner;

public class AuctionServer {
    private static final int PORT = 6000;
    private final String itemName = "Vintage Watch";
    private final int startingPrice = 5000;

    private int currentHighestBid = startingPrice;
    private String currentHighestBidder = "No bids yet";
    private boolean auctionActive = true;

    private final Set<ClientHandler> clients = Collections.synchronizedSet(new HashSet<>());

    public static void main(String[] args) {
        new AuctionServer().start();
    }

    public void start() {
        System.out.println("[SERVER] Starting auction server on port " + PORT);
        System.out.println("[SERVER] Item: " + itemName + " | Starting price: LKR" + startingPrice);

        Thread consoleThread = new Thread(this::monitorConsole);
        consoleThread.start();

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (auctionActive) {
                Socket socket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(this, socket);
                clients.add(handler);
                new Thread(handler).start();
            }
        } catch (IOException e) {
            if (auctionActive) {
                System.err.println("[SERVER] Server error: " + e.getMessage());
            }
        } finally {
            shutdown();
        }
    }

    private void monitorConsole() {
        try (Scanner scanner = new Scanner(System.in)) {
            while (auctionActive) {
                if (!scanner.hasNextLine()) {
                    break;
                }
                String line = scanner.nextLine().trim();
                if ("END".equalsIgnoreCase(line)) {
                    closeAuction();
                }
            }
        }
    }

    public synchronized String getItemName() {
        return itemName;
    }

    public synchronized int getStartingPrice() {
        return startingPrice;
    }

    public synchronized int getCurrentHighestBid() {
        return currentHighestBid;
    }

    public synchronized String getCurrentHighestBidder() {
        return currentHighestBidder;
    }

    public synchronized boolean isAuctionActive() {
        return auctionActive;
    }

    public synchronized boolean submitBid(String bidder, int bidAmount) {
        if (!auctionActive) {
            return false;
        }
        if (bidAmount <= currentHighestBid) {
            return false;
        }
        currentHighestBid = bidAmount;
        currentHighestBidder = bidder;
        return true;
    }

    public void broadcast(String message) {
        synchronized (clients) {
            for (ClientHandler client : clients) {
                client.send(message);
            }
        }
    }

    public void removeClient(ClientHandler client) {
        clients.remove(client);
        System.out.println("[SERVER] Client disconnected: " + client.getUsername());
        broadcast("INFO|Client left auction: " + client.getUsername());
    }

    public void closeAuction() {
        synchronized (this) {
            if (!auctionActive) {
                return;
            }
            auctionActive = false;
        }
        System.out.println("[SERVER] Auction closed. Winner: " + currentHighestBidder + " with LKR" + currentHighestBid);
        broadcast("AUCTION_END|" + currentHighestBidder + "|" + currentHighestBid);
        shutdown();
    }

    private void shutdown() {
        synchronized (clients) {
            for (ClientHandler client : clients) {
                client.send("INFO|Server is shutting down.");
                client.close();
            }
            clients.clear();
        }
        System.out.println("[SERVER] Auction server shutdown complete.");
    }
}
