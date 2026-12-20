package stockguard.dto;

public class StockTransferRequest {

    private int fromStoreId;
    private int toStoreId;
    private int productId;
    private int transferQty;
    private String memo;

    public int getFromStoreId() {
        return fromStoreId;
    }

    public void setFromStoreId(int fromStoreId) {
        this.fromStoreId = fromStoreId;
    }

    public int getToStoreId() {
        return toStoreId;
    }

    public void setToStoreId(int toStoreId) {
        this.toStoreId = toStoreId;
    }

    public int getProductId() {
        return productId;
    }

    public void setProductId(int productId) {
        this.productId = productId;
    }

    public int getTransferQty() {
        return transferQty;
    }

    public void setTransferQty(int transferQty) {
        this.transferQty = transferQty;
    }

    public String getMemo() {
        return memo;
    }

    public void setMemo(String memo) {
        this.memo = memo;
    }
}