# Phân Tích Kịch Bản Phức Tạp: Xử Lý Giỏ Hàng Trong Môi Trường Đa Người Dùng

## 1. Tổng Quan

Tài liệu này mô tả chi tiết một kịch bản làm việc phức tạp trong môi trường thương mại điện tử, phân tích các điểm tiềm ẩn có thể gây lỗi trong `ShoppingCartService`, và đề xuất giải pháp xử lý phù hợp.

---

## 2. Kịch Bản Phức Tạp: "Giảm Tồn Kho Sau Khi Thêm Vào Giỏ"

### 2.1 Mô Tả Kịch Bản

Giả sử hệ thống có sản phẩm **Laptop** với các thuộc tính:
- ID: X
- Tên: "Laptop Dell XPS 13"
- Giá: $1,000
- **Tồn kho ban đầu: 10 chiếc**

#### Bước 1: Người dùng A thêm sản phẩm vào giỏ
- **Thời điểm:** 10:00:00
- **Hành động:** Người dùng A thêm **5 chiếc Laptop** vào giỏ hàng
- **Kết quả:**
  - Giỏ hàng của User A: 5 chiếc
  - Tồn kho hiện tại: 10 chiếc (chưa thay đổi - chỉ là trong giỏ)
  - Giá trong giỏ: $1,000/chiếc

#### Bước 2: Người dùng B mua và hoàn thành thanh toán
- **Thời điểm:** 10:01:00 (ngay sau đó 1 phút)
- **Hành động:** Người dùng B hoàn thành đơn hàng với **3 chiếc Laptop**
- **Kết quả:**
  - Tồn kho giảm từ 10 → **7 chiếc**
  - User A's cart: vẫn có 5 chiếc (nhưng tồn kho đã thay đổi)

#### Bước 3: Người dùng A cố gắng cập nhật số lượng
- **Thời điểm:** 10:02:00
- **Hành động:** Người dùng A cố gắng cập nhật số lượng từ **5 → 7 chiếc**
- **Dự kiến kết quả:** 
  - ✗ **LỖI** - Tồn kho chỉ còn 7 chiếc, nhưng User A muốn 7 chiếc + những chiếc khác đã có = vượt quá
  - ✓ **CHÍNH Xác** - System phải từ chối và thông báo: "Tồn kho không đủ. Yêu cầu: 7, Tồn kho: 7"

---

## 3. Điểm Tiềm Ẩn Gây Lỗi (Potential Issues)

### 3.1 **Race Condition / Concurrent Access**

**Vấn đề:**
- Giữa thời điểm User A kiểm tra tồn kho (bước 1) và thực tế cập nhật (bước 3), tồn kho có thể đã thay đổi do User B mua hàng.
- Nếu không có locking hoặc kiểm tra lại, system có thể cho phép thêm số lượng vượt quá tồn kho thực tế.

**Ngoại lệ có thể xảy ra:**
```
Khoảng trắng thời gian:
- T1: User A kiểm tra tồn kho = 10
- T2: User B giảm tồn kho xuống 7
- T3: User A vẫn tin rằng tồn kho là 10, cố cập nhật lên 15 → LỖI!
```

**Giải pháp:**
- Kiểm tra lại tồn kho **ngay trước khi save** trong database
- Sử dụng optimistic locking hoặc pessimistic locking
- Thực hiện transaction-level checks

---

### 3.2 **Không Kiểm Tra Lại Tồn Kho Hiện Tại**

**Vấn đề:**
- `updateProductQuantity()` chỉ kiểm tra tồn kho 1 lần
- Nếu logic không lấy fresh data từ database, sẽ không biết tồn kho đã thay đổi

**Ngoại lệ:**
```java
// BAD - Không lấy fresh Product từ DB
CartItem item = cart.getItems().get(0);
if (newQuantity > item.getProduct().getStock()) {  // Dùng stale data!
    throw new InsufficientStockException(...);
}
```

**Giải pháp:**
```java
// GOOD - Lấy fresh Product từ DB
Product product = productRepository.findById(productId).orElseThrow(...);
if (newQuantity > product.getStock()) {  // Kiểm tra dữ liệu mới
    throw new InsufficientStockException(...);
}
```

---

### 3.3 **Không Xử Lý Sản Phẩm Bị Xóa (Deleted Product)**

**Vấn đề:**
- Nếu sản phẩm X bị xóa khỏi hệ thống (soft delete: `active = false`)
- User A vẫn có sản phẩm X trong giỏ hàng
- Kếp theo, User A cố cập nhật số lượng → **NullPointerException** hoặc **ProductNotFoundException**

**Ngoại lệ có thể xảy ra:**
```
1. User A có Laptop trong giỏ
2. Admin xóa Laptop khỏi hệ thống (soft delete)
3. User A cố cập nhật số lượng → ERROR: "Sản phẩm không tồn tại"
4. User A không thể xóa sản phẩm này khỏi giỏ → LỗE: "Sản phẩm không có trong giỏ"
```

**Giải pháp:**
- Kiểm tra `active` flag của sản phẩm
- Khi cập nhật/xóa, nên cho phép User xóa sản phẩm deleted khỏi giỏ hàng mà không throw error
- Logout lỗi rõ ràng: "Sản phẩm đã bị xóa khỏi hệ thống"

---

### 3.4 **Tính Toán Tổng Tiền Không Chính Xác**

**Vấn đề:**
- Quy tắc nêu rõ: giá phải tính dựa trên giá **hiện hành**, không phải giá cũ
- Nếu chỉ lưu `priceAtAddTime` và không cập nhật, khi tổng tiền được tính sẽ sai

**Scenario:**
```
1. T1: User A thêm Laptop (giá: $1,000) → Lưu priceAtAddTime = 1,000
2. T2: Admin thay đổi giá Laptop → $900
3. T3: User A cập nhật số lượng từ 5 → 7
   - SAIIII: Tính tổng = 5 * 1,000 + 2 * 1,000 = $7,000
   - ĐÚNG: Tính tổng = 7 * 900 = $6,300
```

**Ngoại lệ:**
- Người dùng bị tính phí cao hơn hoặc thấp hơn giá niêm yết hiện tại
- Doanh thu báo cáo không chính xác

**Giải pháp:**
- Cập nhật `priceAtAddTime` lại khi `updateProductQuantity()` được gọi
- Tính tổng tiền dựa trên giá hiện hành từ database, không dùng giá cũ
- Implement method `recalculateTotalPrice()` để tính lại từ giá hiện tại

---

### 3.5 **Không Xử Lý Số Lượng Âm hoặc Bằng 0**

**Vấn đề:**
- User có thể gửi request với `quantity = 0` hoặc `quantity = -5`
- Nếu không kiểm tra, giỏ hàng sẽ có sản phẩm với số lượng không hợp lệ

**Ngoại lệ:**
```java
// BAD - Không kiểm tra
cart.addItem(product, -3);  // Số lượng âm???
cart.addItem(product, 0);   // Số lượng 0???

// Khi tính tổng tiền:
total = product.getPrice() * 0;  // = 0, nhưng sản phẩm vẫn trong giỏ
```

**Giải pháp:**
```java
if (quantity <= 0) {
    throw new IllegalArgumentException("Số lượng phải lớn hơn 0");
}
```

---

### 3.6 **Không Xử Lý Cộng Tích Lũy (Accumulation) Khi Thêm Cùng Sản Phẩm**

**Vấn đề:**
- Khi User A thêm 5 sản phẩm, sau đó thêm 3 sản phẩm nữa
- Cần kiểm tra tồn kho cho **tổng 8 sản phẩm**, không phải 3 sản phẩm

**Kịch bản sai lầm:**
```
1. Tồn kho: 10
2. User A thêm 5 → OK (5 ≤ 10)
3. User A lại thêm 6 → LỖI (nhưng nếu chỉ kiểm tra 6 ≤ 10, sẽ OK sai!)
   Tổng cộng sẽ là 11 → sai!
```

**Giải pháp:**
```java
Optional<CartItem> existingItem = cart.getItems().stream()
    .filter(item -> item.getProduct().getId().equals(productId))
    .findFirst();

if (existingItem.isPresent()) {
    Integer totalQuantity = existingItem.get().getQuantity() + newQuantity;
    if (product.getStock() < totalQuantity) {  // Kiểm tra TỔNG
        throw new InsufficientStockException(...);
    }
}
```

---

### 3.7 **Không Tự Động Tạo Giỏ Hàng Mới**

**Vấn đề:**
- Nếu User không có giỏ hàng, `updateProductQuantity()` sẽ throw `ProductNotFoundException`
- User không thể cập nhật một sản phẩm mà không lần nào thêm (vô lý nhưng cần xử lý)

**Ngoại lệ:**
```
User A: Giỏ hàng chưa tồn tại
Request: updateProductQuantity(userId, productId, 5)
Expected: Tạo giỏ mới hoặc throw meaningful error
Actual: ProductNotFoundException, message không rõ
```

**Giải pháp:**
- `addProductToCart()` tự động tạo giỏ nếu chưa tồn tại
- `updateProductQuantity()` và `removeProductFromCart()` kiểm tra và throw error rõ ràng

---

### 3.8 **Vấn Đề Về Consistency (Tính Nhất Quán)**

**Vấn đề:**
- Giữa các operation, dữ liệu Cart và Product có thể mất consistency
- Ví dụ: CartItem lưu `priceAtAddTime` nhưng Product đã xóa hoặc thay đổi

**Ngoại lệ:**
```
1. CartItem.product_id = 5, price = 1000
2. Admin xóa Product(id=5)
3. CartItem vẫn reference product.id=5 (foreign key constraint!)
4. SELECT * FROM cart_items WHERE product_id = 5
   → Product không tồn tại → Null reference → NPE
```

**Giải pháp:**
- Implement soft delete (`active = false`) thay vì hard delete
- Khi lấy CartItem, EAGER load Product để phát hiện ngay
- Validate presence trước khi update/delete

---

## 4. Ánh Xạ Vấn Đề Vào Test Cases

| Test Case | Vấn Đề Được Kiểm Tra |
|-----------|---------------------|
| `testUpdateProductQuantity_Fail_InventoryReduced` | Race condition - tồn kho giảm sau khi thêm |
| `testAddProductToCart_Fail_InsufficientStock` | Kiểm tra tồn kho không đủ |
| `testAddProductToCart_EdgeCase_InventoryReduction` | Scenario phức tạp từ phần 1 |
| `testUpdateProductQuantity_Fail_InvalidQuantity` | Số lượng âm/0 |
| `testUpdateProductQuantity_Success_PriceUpdate` | Cập nhật giá theo giá hiện hành |
| `testRemoveProductFromCart_Success_DeletedProduct` | Xóa sản phẩm đã inactive |
| `testAddProductToCart_Fail_ProductInactive` | Sản phẩm bị xóa không thêm được |
| `testAddProductToCart_AutoCreateCart` | Tự động tạo giỏ mới |

---

## 5. Các Lỗi Không Mong Muốn Có Thể Xảy Ra

### 5.1 **HTTP 500 - Internal Server Error**
```
Khi User A cố xóa sản phẩm đã bị xóa khỏi hệ thống:
- ProductRepository.findById() trả về Optional.empty()
- Code cố gọi .get() trên Optional.empty()
- → NoSuchElementException → HTTP 500
```

### 5.2 **Trò Chơi Giá** (Price Gaming)
```
User A biết giá sẽ giảm ngày mai:
- Thêm 100 chiếc vào giỏ ngày hôm nay (giá cao)
- Cập nhật số lượng ngày mai (khi tồn kho giảm)
- Bị tính phí theo giá cũ (cao) mà không bao giờ thanh toán
→ Doanh thu mất do sử dụng priceAtAddTime cũ
```

### 5.3 **Negative Stock** (Tồn Kho Âm)
```
Nếu không có database constraint:
- Kiểm tra tồn kho không chặt chẽ
- 2 User cùng mua 6 từ 10 sản phẩm (giải pháp race condition)
- Stock = 10 - 6 - 6 = -2 (âm!) ← LỖI
```

### 5.4 **Không Thể Xóa Sản Phẩm Khỏi Giỏ**
```
User A có sản phẩm trong giỏ, sản phẩm bị xóa:
- removeProductFromCart() gọi productRepository.findById()
- Nếu không kiểm tra null, throw exception
- User không thể xóa sản phẩm này → giỏ bị "khoá"
```

---

## 6. Recommendations

### 6.1 **Best Practices**

1. **Kiểm Tra Lại Tồn Kho Ngay Trước Save**
   ```java
   Product freshProduct = productRepository.findById(productId).orElseThrow(...);
   if (freshProduct.getStock() < requiredQuantity) {
       throw new InsufficientStockException(...);
   }
   ```

2. **Luôn Cập Nhật Giá Hiện Hành**
   ```java
   cartItem.setPriceAtAddTime(product.getPrice());  // Dùng giá mới
   ```

3. **Xử Lý Sản Phẩm Deleted Một Cách Graceful**
   ```java
   if (!product.isActive()) {
       throw new ProductNotFoundException("Product no longer available");
   }
   ```

4. **Validate Input Ngay Đầu**
   ```java
   if (quantity <= 0) {
       throw new IllegalArgumentException("Quantity must be positive");
   }
   ```

5. **Sử Dụng Soft Delete**
   - Never delete data, set `active = false`
   - Cho phép user xóa sản phẩm inactive khỏi giỏ mà không throw error

6. **Transaction Management**
   - Đánh dấu method với `@Transactional`
   - Đảm bảo atomicity của các operation

7. **Logging Chi Tiết**
   - Log tất cả các thay đổi tồn kho
   - Log các ngoại lệ để debug

---

## 7. Kết Luận

Kịch bản phức tạp này cho thấy rằng xây dựng một hệ thống giỏ hàng robust đòi hỏi:

1. **Kiểm tra kỹ lưỡng** ở tất cả các điểm critical
2. **Re-validation** trước khi persist dữ liệu
3. **Handling ngoại lệ** một cách rõ ràng và helpful
4. **Consistency** giữa các entities
5. **Comprehensive testing** với many edge cases

Những vấn đề này, nếu không được xử lý, sẽ dẫn đến:
- Trải nghiệm người dùng tệ hại
- Mất doanh thu
- Data inconsistency
- System instability

