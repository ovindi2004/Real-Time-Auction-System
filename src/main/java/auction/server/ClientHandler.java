package auction.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class ClientHandler implements Runnable {
    private final AuctionServer server;
    private final Socket socket;
    private PrintWriter writer;
    private BufferedReader reader;
    private String username = "Unknown";
    private boolean connected = true;

    public ClientHandler(AuctionServer server, Socket socket) {
        this.server = server;
        this.socket = socket;
    }

    @Override
    public void run() {
        try {
            writer = new PrintWriter(socket.getOutputStream(), true);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            writer.println("WELCOME|Connected to auction server");

            String line = reader.readLine();
            if (line != null && line.startsWith("JOIN|")) {
                username = line.substring(5).trim();
                if (username.isEmpty()) {
                    username = "Anonymous";
                }
                System.out.println("[SERVER] New client joined: " + username + " from " + socket.getRemoteSocketAddress());
                sendInitialState();
                server.broadcast("INFO|" + username + " joined the auction.");
            } else {
                send("ERROR|Invalid join request");
                close();
                return;
            }

            while (connected && server.isAuctionActive()) {
                line = reader.readLine();
                if (line == null) {
                    break;
                }
                handleMessage(line.trim());
            }
        } catch (IOException e) {
            if (connected) {
                System.err.println("[SERVER] Client error for " + username + ": " + e.getMessage());
            }
        } finally {
            close();
            server.removeClient(this);
        }
    }

    private void sendInitialState() {
        send("STATE|" + server.getItemName() + "|" + server.getStartingPrice() + "|" + server.getCurrentHighestBid() + "|" + server.getCurrentHighestBidder());
    }

    private void handleMessage(String message) {
        if (message.startsWith("BID|")) {
            handleBid(message);
        } else if (message.startsWith("QUIT")) {
            close();
        } else {
            send("ERROR|Unknown command");
        }
    }

    private void handleBid(String message) {
        String amountText = message.substring(4).trim();
        try {
            int bidAmount = Integer.parseInt(amountText);
            synchronized (server) {
                if (!server.isAuctionActive()) {
                    send("REJECT|Auction has already ended.");
                    return;
                }
                if (bidAmount > server.getCurrentHighestBid()) {
                    boolean accepted = server.submitBid(username, bidAmount);
                    if (accepted) {
                        String broadcast = "BID_ACCEPTED|" + username + "|" + bidAmount;
                        System.out.println("[SERVER] Bid accepted from " + username + ": LKR" + bidAmount);
                        server.broadcast(broadcast);
                    } else {
                        send("REJECT|Bid not higher than current highest bid.");
                        System.out.println("[SERVER] Invalid bid from " + username + ": LKR" + bidAmount);
                    }
                } else {
                    send("REJECT|Your bid must be higher than LKR" + server.getCurrentHighestBid() + ".");
                    System.out.println("[SERVER] Invalid bid from " + username + ": LKR" + bidAmount);
                }
            }
        } catch (NumberFormatException e) {
            send("ERROR|Invalid bid amount. Enter an integer value.");
        }
    }

    public void send(String message) {
        if (writer != null) {
            writer.println(message);
        }
    }

    public void close() {
        connected = false;
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignore) {
        }
    }

    public String getUsername() {
        return username;
    }
}
