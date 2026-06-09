package auction.client;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.Optional;

public class AuctionClientApp extends Application {
    private Socket socket;
    private PrintWriter writer;
    private BufferedReader reader;
    private Thread listenerThread;

    private Label itemLabel;
    private Label currentBidLabel;
    private TextArea historyArea;
    private TextField bidField;
    private Button placeBidButton;
    private Button disconnectButton;

    private String username;

    @Override
    public void start(Stage stage) {
        if (!showLoginDialog()) {
            Platform.exit();
            return;
        }

        itemLabel = new Label("Item: connecting...");
        currentBidLabel = new Label("Current highest bid: connecting...");
        historyArea = new TextArea();
        historyArea.setEditable(false);
        historyArea.setWrapText(true);

        bidField = new TextField();
        bidField.setPromptText("Enter bid amount");
        placeBidButton = new Button("Place Bid");
        placeBidButton.setOnAction(event -> placeBid());

        disconnectButton = new Button("Disconnect");
        disconnectButton.setOnAction(event -> disconnect());

        HBox bidBox = new HBox(8, bidField, placeBidButton, disconnectButton);
        bidBox.setPadding(new Insets(10, 0, 0, 0));

        VBox content = new VBox(12,
                itemLabel,
                currentBidLabel,
                new Label("Bid history:"),
                new ScrollPane(historyArea),
                bidBox
        );
        content.setPadding(new Insets(16));
        content.setPrefSize(540, 420);

        stage.setScene(new Scene(content));
        stage.setTitle("Realtime Auction Client");
        stage.setOnCloseRequest(event -> disconnect());
        stage.show();

        connectToServer();
    }

    private boolean showLoginDialog() {
        TextInputDialog usernameDialog = new TextInputDialog();
        usernameDialog.setTitle("Join Auction");
        usernameDialog.setHeaderText("Enter your bidder name:");
        Optional<String> usernameResult = usernameDialog.showAndWait();
        if (usernameResult.isEmpty() || usernameResult.get().trim().isEmpty()) {
            return false;
        }
        username = usernameResult.get().trim();

        TextInputDialog serverDialog = new TextInputDialog("localhost");
        serverDialog.setTitle("Server Address");
        serverDialog.setHeaderText("Enter the auction server IP:");
        Optional<String> serverResult = serverDialog.showAndWait();
        if (serverResult.isEmpty() || serverResult.get().trim().isEmpty()) {
            return false;
        }
        String serverIp = serverResult.get().trim();
        connectAndSendJoin(serverIp);
        return socket != null && socket.isConnected();
    }

    private void connectAndSendJoin(String serverIp) {
        try {
            socket = new Socket(serverIp, 6000);
            writer = new PrintWriter(socket.getOutputStream(), true);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            writer.println("JOIN|" + username);
        } catch (IOException e) {
            appendHistory("ERROR: Could not connect to server at " + serverIp + ".");
            socket = null;
        }
    }

    private void connectToServer() {
        if (socket == null || writer == null || reader == null) {
            return;
        }
        listenerThread = new Thread(this::listenToServer);
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    private void listenToServer() {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                handleServerMessage(line.trim());
            }
        } catch (IOException ignored) {
        } finally {
            Platform.runLater(this::disableInput);
        }
    }

    private void handleServerMessage(String message) {
        if (message.startsWith("WELCOME|")) {
            appendHistory("Connected to auction server.");
        } else if (message.startsWith("STATE|")) {
            String[] parts = message.split("\\|", 5);
            if (parts.length >= 5) {
                updateItem(parts[1], parts[2], parts[3], parts[4]);
                appendHistory("Auction started. Item: " + parts[1] + ", starting price: LKR" + parts[2]);
            }
        } else if (message.startsWith("INFO|")) {
            appendHistory(partsAfter(message, "INFO|"));
        } else if (message.startsWith("BID_ACCEPTED|")) {
            String[] parts = message.split("\\|", 3);
            if (parts.length == 3) {
                String bidder = parts[1];
                String amount = parts[2];
                Platform.runLater(() -> currentBidLabel.setText("Current highest bid: LKR" + amount + " by " + bidder));
                appendHistory("BID ACCEPTED: " + bidder + " placed LKR" + amount + ".");
            }
        } else if (message.startsWith("REJECT|")) {
            appendHistory("BID REJECTED: " + partsAfter(message, "REJECT|"));
        } else if (message.startsWith("ERROR|")) {
            appendHistory("ERROR: " + partsAfter(message, "ERROR|"));
        } else if (message.startsWith("AUCTION_END|")) {
            String[] parts = message.split("\\|", 3);
            if (parts.length == 3) {
                String winner = parts[1];
                String amount = parts[2];
                appendHistory("AUCTION ENDED: Winner is " + winner + " with LKR" + amount + ".");
                Platform.runLater(() -> {
                    disableInput();
                    currentBidLabel.setText("Auction ended. Winner: " + winner + " (LKR" + amount + ")");
                });
            }
        } else {
            appendHistory("SERVER: " + message);
        }
    }

    private void updateItem(String itemName, String startingPrice, String currentBid, String currentBidder) {
        Platform.runLater(() -> {
            itemLabel.setText("Item: " + itemName + " (starting LKR" + startingPrice + ")");
            currentBidLabel.setText("Current highest bid: LKR" + currentBid + " by " + currentBidder);
        });
    }

    private void placeBid() {
        String text = bidField.getText().trim();
        if (text.isEmpty() || writer == null) {
            return;
        }

        try {
            int amount = Integer.parseInt(text);
            writer.println("BID|" + amount);
            appendHistory("You submitted bid: LKR" + amount);
            bidField.clear();
        } catch (NumberFormatException e) {
            appendHistory("ERROR: Please enter a whole number bid.");
        }
    }

    private void disconnect() {
        if (writer != null) {
            writer.println("QUIT");
        }
        closeConnection();
        appendHistory("Disconnected from auction server.");
        disableInput();
    }

    private void closeConnection() {
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    private void disableInput() {
        bidField.setDisable(true);
        placeBidButton.setDisable(true);
    }

    private void appendHistory(String message) {
        Platform.runLater(() -> {
            historyArea.appendText(message + "\n");
        });
    }

    private String partsAfter(String message, String prefix) {
        return message.substring(Math.min(prefix.length(), message.length()));
    }

    @Override
    public void stop() {
        closeConnection();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
