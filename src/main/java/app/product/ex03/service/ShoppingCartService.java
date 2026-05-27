package app.product.ex03.service;

import app.product.ex03.entity.CartItem;
import app.product.ex03.entity.Product;
import app.product.ex03.entity.ShoppingCart;
import app.product.ex03.exception.InsufficientStockException;
import app.product.ex03.exception.ProductNotFoundException;
import app.product.ex03.repository.CartRepository;
import app.product.ex03.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.Optional;

@Service
@Transactional
public class ShoppingCartService {

    private final CartRepository cartRepository;
    private final ProductRepository productRepository;

    public ShoppingCartService(CartRepository cartRepository, ProductRepository productRepository) {
        this.cartRepository = cartRepository;
        this.productRepository = productRepository;
    }

    /**
     * Thêm sản phẩm vào giỏ hàng
     * Quy tắc:
     * - Kiểm tra tồn kho: sản phẩm phải có đủ số lượng
     * - Số lượng phải dương (> 0)
     * - Sản phẩm phải hoạt động (active)
     * - Nếu giỏ chưa tồn tại, tự động tạo giỏ mới
     * - Nếu sản phẩm đã có trong giỏ, cập nhật số lượng
     */
    public ShoppingCart addProductToCart(Long userId, Long productId, Integer quantity) {
        // Kiểm tra số lượng dương
        if (quantity <= 0) {
            throw new IllegalArgumentException("Số lượng phải lớn hơn 0");
        }

        // Tìm sản phẩm
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ProductNotFoundException("Sản phẩm không tồn tại"));

        // Kiểm tra sản phẩm có đang hoạt động
        if (!product.getActive()) {
            throw new ProductNotFoundException("Sản phẩm đã bị xóa khỏi hệ thống");
        }

        // Kiểm tra tồn kho
        if (product.getStock() < quantity) {
            throw new InsufficientStockException(
                String.format("Tồn kho không đủ. Yêu cầu: %d, Tồn kho: %d", quantity, product.getStock())
            );
        }

        // Lấy hoặc tạo giỏ hàng
        ShoppingCart cart = cartRepository.findByUserId(userId)
            .orElseGet(() -> {
                ShoppingCart newCart = new ShoppingCart();
                newCart.setUserId(userId);
                return newCart;
            });

        // Tìm CartItem nếu đã tồn tại
        Optional<CartItem> existingItem = cart.getItems().stream()
            .filter(item -> item.getProduct().getId().equals(productId))
            .findFirst();

        if (existingItem.isPresent()) {
            CartItem item = existingItem.get();
            Integer newQuantity = item.getQuantity() + quantity;

            // Kiểm tra tồn kho cho số lượng mới
            if (product.getStock() < newQuantity) {
                throw new InsufficientStockException(
                    String.format("Tồn kho không đủ. Yêu cầu: %d, Tồn kho: %d", newQuantity, product.getStock())
                );
            }

            item.setQuantity(newQuantity);
        } else {
            // Tạo CartItem mới
            CartItem newItem = new CartItem();
            newItem.setShoppingCart(cart);
            newItem.setProduct(product);
            newItem.setQuantity(quantity);
            newItem.setPriceAtAddTime(product.getPrice());
            cart.getItems().add(newItem);
        }

        // Tính toán lại tổng tiền từ giá hiện hành
        recalculateTotalPrice(cart);

        return cartRepository.save(cart);
    }

    /**
     * Cập nhật số lượng sản phẩm trong giỏ hàng
     * Quy tắc:
     * - Số lượng phải dương (> 0)
     * - Phải kiểm tra lại tồn kho hiện tại (có thể đã giảm do người dùng khác mua)
     * - Giá luôn được tính dựa trên giá hiện hành
     */
    public ShoppingCart updateProductQuantity(Long userId, Long productId, Integer newQuantity) {
        // Kiểm tra số lượng dương
        if (newQuantity <= 0) {
            throw new IllegalArgumentException("Số lượng phải lớn hơn 0");
        }

        // Lấy giỏ hàng
        ShoppingCart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ProductNotFoundException("Giỏ hàng của người dùng không tồn tại"));

        // Tìm CartItem
        CartItem cartItem = cart.getItems().stream()
            .filter(item -> item.getProduct().getId().equals(productId))
            .findFirst()
            .orElseThrow(() -> new ProductNotFoundException("Sản phẩm không có trong giỏ hàng"));

        // Tìm sản phẩm để kiểm tra tồn kho hiện tại
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ProductNotFoundException("Sản phẩm không tồn tại"));

        // Kiểm tra sản phẩm có đang hoạt động
        if (!product.getActive()) {
            throw new ProductNotFoundException("Sản phẩm đã bị xóa khỏi hệ thống");
        }

        // Kiểm tra tồn kho hiện tại (có thể đã thay đổi)
        if (product.getStock() < newQuantity) {
            throw new InsufficientStockException(
                String.format("Tồn kho không đủ. Yêu cầu: %d, Tồn kho: %d", newQuantity, product.getStock())
            );
        }

        // Cập nhật số lượng
        cartItem.setQuantity(newQuantity);

        // Cập nhật giá theo giá hiện hành (không phải giá cũ)
        cartItem.setPriceAtAddTime(product.getPrice());

        // Tính toán lại tổng tiền
        recalculateTotalPrice(cart);

        return cartRepository.save(cart);
    }

    /**
     * Xóa sản phẩm khỏi giỏ hàng
     * Quy tắc:
     * - Xóa CartItem khỏi danh sách
     * - Kiểm tra nếu sản phẩm đã bị xóa khỏi hệ thống, vẫn cho phép xóa khỏi giỏ
     * - Tính toán lại tổng tiền
     */
    public ShoppingCart removeProductFromCart(Long userId, Long productId) {
        // Lấy giỏ hàng
        ShoppingCart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ProductNotFoundException("Giỏ hàng của người dùng không tồn tại"));

        // Tìm và xóa CartItem
        CartItem cartItem = cart.getItems().stream()
            .filter(item -> item.getProduct().getId().equals(productId))
            .findFirst()
            .orElseThrow(() -> new ProductNotFoundException("Sản phẩm không có trong giỏ hàng"));

        cart.getItems().remove(cartItem);

        // Tính toán lại tổng tiền
        recalculateTotalPrice(cart);

        return cartRepository.save(cart);
    }

    /**
     * Lấy giỏ hàng của người dùng
     */
    @Transactional(readOnly = true)
    public ShoppingCart getCart(Long userId) {
        return cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ProductNotFoundException("Giỏ hàng của người dùng không tồn tại"));
    }

    /**
     * Tính toán lại tổng tiền dựa trên giá hiện hành của các sản phẩm
     */
    private void recalculateTotalPrice(ShoppingCart cart) {
        BigDecimal total = BigDecimal.ZERO;

        for (CartItem item : cart.getItems()) {
            // Lấy giá hiện hành của sản phẩm
            Product product = productRepository.findById(item.getProduct().getId())
                .orElse(item.getProduct());

            // Tính: số lượng × giá hiện hành
            BigDecimal itemTotal = product.getPrice()
                .multiply(new BigDecimal(item.getQuantity()));

            total = total.add(itemTotal);
        }

        cart.setTotalPrice(total);
    }

    /**
     * Xóa giỏ hàng
     */
    public void deleteCart(Long userId) {
        ShoppingCart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new ProductNotFoundException("Giỏ hàng của người dùng không tồn tại"));

        cartRepository.delete(cart);
    }
}

