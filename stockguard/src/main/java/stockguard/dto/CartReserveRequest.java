package stockguard.dto;

public class CartReserveRequest {

    private int userId;
    private int storeId;
    private int productId;
    private int reserveQty;
    private int ttlMinutes;

    public int getUserId() {
        return userId;
    }

    public void setUserId(int userId) {
        this.userId = userId;
    }

    public int getStoreId() {
        return storeId;
    }

    public void setStoreId(int storeId) {
        this.storeId = storeId;
    }

    public int getProductId() {
        return productId;
    }

    public void setProductId(int productId) {
        this.productId = productId;
    }

    public int getReserveQty() {
        return reserveQty;
    }

    public void setReserveQty(int reserveQty) {
        this.reserveQty = reserveQty;
    }

    public int getTtlMinutes() {
        return ttlMinutes;
    }

    public void setTtlMinutes(int ttlMinutes) {
        this.ttlMinutes = ttlMinutes;
    }
}