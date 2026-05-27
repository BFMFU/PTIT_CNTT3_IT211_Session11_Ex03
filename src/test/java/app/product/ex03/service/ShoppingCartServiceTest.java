package app.product.ex03.service;

import app.product.ex03.entity.CartItem;
import app.product.ex03.entity.Product;
import app.product.ex03.entity.ShoppingCart;
import app.product.ex03.exception.InsufficientStockException;
import app.product.ex03.exception.ProductNotFoundException;
import app.product.ex03.repository.CartRepository;
import app.product.ex03.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Test class cho ShoppingCartService
 * Kiểm thử kỹ lưỡng ba phương thức chính:
 * - addProductToCart
 * - updateProductQuantity
 * - removeProductFromCart
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ShoppingCartService Unit Tests")
class ShoppingCartServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CartRepository cartRepository;

    @InjectMocks
    private ShoppingCartService shoppingCartService;

    private Product testProduct;
    private ShoppingCart testCart;
    private CartItem testCartItem;

    @BeforeEach
    void setUp() {
        // Tạo sản phẩm test
        testProduct = new Product();
        testProduct.setId(1L);
        testProduct.setName("Laptop");
        testProduct.setDescription("High-end laptop");
        testProduct.setPrice(new BigDecimal("1000.00"));
        testProduct.setStock(10);
        testProduct.setActive(true);
        testProduct.setCreatedAt(LocalDateTime.now());

        // Tạo giỏ hàng test
        testCart = new ShoppingCart();
        testCart.setId(1L);
        testCart.setUserId(1L);
        testCart.setItems(new ArrayList<>());
        testCart.setTotalPrice(BigDecimal.ZERO);
        testCart.setCreatedAt(LocalDateTime.now());

        // Tạo CartItem test
        testCartItem = new CartItem();
        testCartItem.setId(1L);
        testCartItem.setShoppingCart(testCart);
        testCartItem.setProduct(testProduct);
        testCartItem.setQuantity(5);
        testCartItem.setPriceAtAddTime(new BigDecimal("1000.00"));
        testCartItem.setCreatedAt(LocalDateTime.now());
    }

    // ==================== TEST CASES FOR addProductToCart ====================

    @Test
    @DisplayName("Happy Path: Thêm sản phẩm mới vào giỏ hàng trống")
    void testAddProductToCart_Success_NewProduct() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer quantity = 5;

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.findByUserId(userId)).thenReturn(Optional.empty());
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.addProductToCart(userId, productId, quantity);

        // Assert
        assertNotNull(result);
        verify(productRepository, times(1)).findById(productId);
        verify(cartRepository, times(1)).findByUserId(userId);

        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(userId, savedCart.getUserId());
        assertEquals(1, savedCart.getItems().size());

        CartItem addedItem = savedCart.getItems().get(0);
        assertEquals(productId, addedItem.getProduct().getId());
        assertEquals(quantity, addedItem.getQuantity());
        assertEquals(testProduct.getPrice(), addedItem.getPriceAtAddTime());
    }

    @Test
    @DisplayName("Happy Path: Thêm sản phẩm vào giỏ hàng đã tồn tại")
    void testAddProductToCart_Success_ExistingCart() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer additionalQuantity = 3;

        testCart.getItems().add(testCartItem);

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.addProductToCart(userId, productId, additionalQuantity);

        // Assert
        assertNotNull(result);
        verify(cartRepository, times(1)).save(any(ShoppingCart.class));

        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(1, savedCart.getItems().size());
        assertEquals(8, savedCart.getItems().get(0).getQuantity()); // 5 + 3
    }

    @Test
    @DisplayName("Unhappy Path: Thêm sản phẩm không tồn tại")
    void testAddProductToCart_Fail_ProductNotFound() {
        // Arrange
        Long userId = 1L;
        Long productId = 999L;
        Integer quantity = 5;

        when(productRepository.findById(productId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.addProductToCart(userId, productId, quantity)
        );

        verify(productRepository, times(1)).findById(productId);
        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Thêm số lượng âm hoặc bằng 0")
    void testAddProductToCart_Fail_InvalidQuantity() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        // Act & Assert - negative quantity
        assertThrows(IllegalArgumentException.class, () ->
            shoppingCartService.addProductToCart(userId, productId, -5)
        );

        // Act & Assert - zero quantity
        assertThrows(IllegalArgumentException.class, () ->
            shoppingCartService.addProductToCart(userId, productId, 0)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Tồn kho không đủ khi thêm sản phẩm")
    void testAddProductToCart_Fail_InsufficientStock() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer quantity = 20; // Vượt quá tồn kho 10

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));

        // Act & Assert
        assertThrows(InsufficientStockException.class, () ->
            shoppingCartService.addProductToCart(userId, productId, quantity)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Thêm sản phẩm đã bị xóa (inactive)")
    void testAddProductToCart_Fail_ProductInactive() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer quantity = 5;

        testProduct.setActive(false); // Sản phẩm bị xóa

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.addProductToCart(userId, productId, quantity)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Edge Case: Scenario phức tạp - Giảm tồn kho sau khi thêm vào giỏ")
    void testAddProductToCart_EdgeCase_InventoryReduction() {
        // Scenario từ phần 1:
        // - User A thêm 5 sản phẩm X
        // - User B mua 3 sản phẩm X (giảm tồn kho)
        // - User A cộng thêm 3 sản phẩm X (nâng lên 8), nhưng tồn kho chỉ còn 7

        Long userAId = 1L;
        Long userBId = 2L;
        Long productId = 1L;

        // User A thêm 5 sản phẩm
        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.findByUserId(userAId)).thenReturn(Optional.empty());
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        ShoppingCart cartA = shoppingCartService.addProductToCart(userAId, productId, 5);
        assertEquals(1, cartA.getItems().size());
        assertEquals(5, cartA.getItems().get(0).getQuantity());

        // Simulate User B mua 3, tồn kho giảm xuống 7
        testProduct.setStock(7);

        // User A cộng 3 nữa (tổng 8), nhưng tồn kho chỉ 7 - FAIL
        cartA.getItems().add(testCartItem);
        when(cartRepository.findByUserId(userAId)).thenReturn(Optional.of(cartA));

        assertThrows(InsufficientStockException.class, () ->
            shoppingCartService.addProductToCart(userAId, productId, 3)
        );
    }

    // ==================== TEST CASES FOR updateProductQuantity ====================

    @Test
    @DisplayName("Happy Path: Cập nhật số lượng sản phẩm trong giỏ")
    void testUpdateProductQuantity_Success() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer newQuantity = 8;

        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.updateProductQuantity(userId, productId, newQuantity);

        // Assert
        assertNotNull(result);
        verify(cartRepository, times(1)).save(any(ShoppingCart.class));

        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(newQuantity, savedCart.getItems().get(0).getQuantity());
    }

    @Test
    @DisplayName("Unhappy Path: Cập nhật số lượng vượt quá tồn kho sau khi giảm")
    void testUpdateProductQuantity_Fail_InventoryReduced() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer newQuantity = 12; // Vượt quá tồn kho

        // Tồn kho giảm từ 10 xuống 7
        testProduct.setStock(7);
        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));

        // Act & Assert
        assertThrows(InsufficientStockException.class, () ->
            shoppingCartService.updateProductQuantity(userId, productId, newQuantity)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Cập nhật số lượng sản phẩm không có trong giỏ")
    void testUpdateProductQuantity_Fail_ProductNotInCart() {
        // Arrange
        Long userId = 1L;
        Long productId = 999L;
        Integer newQuantity = 5;

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.updateProductQuantity(userId, productId, newQuantity)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Cập nhật số lượng âm hoặc bằng 0")
    void testUpdateProductQuantity_Fail_InvalidQuantity() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));

        // Act & Assert - negative quantity
        assertThrows(IllegalArgumentException.class, () ->
            shoppingCartService.updateProductQuantity(userId, productId, -5)
        );

        // Act & Assert - zero quantity
        assertThrows(IllegalArgumentException.class, () ->
            shoppingCartService.updateProductQuantity(userId, productId, 0)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Unhappy Path: Cập nhật sản phẩm đã bị xóa (inactive)")
    void testUpdateProductQuantity_Fail_ProductInactive() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer newQuantity = 8;

        testProduct.setActive(false);
        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.updateProductQuantity(userId, productId, newQuantity)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Happy Path: Cập nhật giá sản phẩm theo giá hiện hành")
    void testUpdateProductQuantity_Success_PriceUpdate() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer newQuantity = 8;
        BigDecimal newPrice = new BigDecimal("1200.00");

        testProduct.setPrice(newPrice); // Giá sản phẩm tăng
        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.updateProductQuantity(userId, productId, newQuantity);

        // Assert
        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        CartItem updatedItem = savedCart.getItems().get(0);
        assertEquals(newPrice, updatedItem.getPriceAtAddTime());
    }

    // ==================== TEST CASES FOR removeProductFromCart ====================

    @Test
    @DisplayName("Happy Path: Xóa sản phẩm khỏi giỏ hàng")
    void testRemoveProductFromCart_Success() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.removeProductFromCart(userId, productId);

        // Assert
        assertNotNull(result);
        verify(cartRepository, times(1)).save(any(ShoppingCart.class));

        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(0, savedCart.getItems().size()); // Sản phẩm đã bị xóa
    }

    @Test
    @DisplayName("Unhappy Path: Xóa sản phẩm không có trong giỏ")
    void testRemoveProductFromCart_Fail_ProductNotInCart() {
        // Arrange
        Long userId = 1L;
        Long productId = 999L;

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.removeProductFromCart(userId, productId)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Happy Path: Xóa sản phẩm đã bị xóa khỏi hệ thống nhưng vẫn trong giỏ")
    void testRemoveProductFromCart_Success_DeletedProduct() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        // Sản phẩm tồn tại trong giỏ nhưng đã inactive trong hệ thống
        testProduct.setActive(false);
        testCart.getItems().add(testCartItem);

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act - Vẫn có thể xóa khỏi giỏ
        ShoppingCart result = shoppingCartService.removeProductFromCart(userId, productId);

        // Assert
        assertNotNull(result);
        verify(cartRepository, times(1)).save(any(ShoppingCart.class));
    }

    @Test
    @DisplayName("Edge Case: Xóa sản phẩm khỏi giỏ rỗng")
    void testRemoveProductFromCart_Fail_EmptyCart() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        // Giỏ hàng trống
        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));

        // Act & Assert
        assertThrows(ProductNotFoundException.class, () ->
            shoppingCartService.removeProductFromCart(userId, productId)
        );

        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("Edge Case: Xóa sản phẩm cuối cùng trong giỏ - Giỏ trở thành trống")
    void testRemoveProductFromCart_Success_LastProduct() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;

        testCart.getItems().add(testCartItem); // Chỉ có 1 sản phẩm

        when(cartRepository.findByUserId(userId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(testCart);

        // Act
        ShoppingCart result = shoppingCartService.removeProductFromCart(userId, productId);

        // Assert
        assertNotNull(result);
        assertEquals(0, result.getItems().size());
        assertEquals(BigDecimal.ZERO, result.getTotalPrice());
    }

    // ==================== ADDITIONAL TEST CASES ====================

    @Test
    @DisplayName("Test: Kiểm tra giỏ hàng tự động tạo khi thêm sản phẩm")
    void testAddProductToCart_AutoCreateCart() {
        // Arrange
        Long userId = 5L;
        Long productId = 1L;
        Integer quantity = 3;

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.findByUserId(userId)).thenReturn(Optional.empty());

        ShoppingCart newCart = new ShoppingCart();
        newCart.setUserId(userId);
        newCart.setItems(new ArrayList<>());
        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(newCart);

        // Act
        ShoppingCart result = shoppingCartService.addProductToCart(userId, productId, quantity);

        // Assert
        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(userId, savedCart.getUserId());
    }

    @Test
    @DisplayName("Test: Tính toán tổng tiền chính xác với giá hiện hành")
    void testAddProductToCart_CorrectTotalPrice() {
        // Arrange
        Long userId = 1L;
        Long productId = 1L;
        Integer quantity = 5;
        BigDecimal expectedTotal = testProduct.getPrice().multiply(new BigDecimal(quantity));

        when(productRepository.findById(productId)).thenReturn(Optional.of(testProduct));
        when(cartRepository.findByUserId(userId)).thenReturn(Optional.empty());

        ShoppingCart newCart = new ShoppingCart();
        newCart.setUserId(userId);
        newCart.setItems(new ArrayList<>());
        newCart.setTotalPrice(expectedTotal);

        when(cartRepository.save(any(ShoppingCart.class))).thenReturn(newCart);

        // Act
        ShoppingCart result = shoppingCartService.addProductToCart(userId, productId, quantity);

        // Assert
        ArgumentCaptor<ShoppingCart> cartCaptor = ArgumentCaptor.forClass(ShoppingCart.class);
        verify(cartRepository, times(1)).save(cartCaptor.capture());

        ShoppingCart savedCart = cartCaptor.getValue();
        assertEquals(expectedTotal, savedCart.getTotalPrice());
    }
}

