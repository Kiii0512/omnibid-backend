package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.ImageValidator;
import com.omnibid.dto.product.ProductCreateRequest;
import com.omnibid.dto.product.ProductImageResponse;
import com.omnibid.dto.product.ProductResponse;
import com.omnibid.dto.product.ProductUpdateRequest;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.impl.ProductServiceImpl;
import com.omnibid.support.FakeImageStorageService;
import com.omnibid.test.DirectTransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    private static final byte[] VALID_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    };
    private static final byte[] FAKE_PDF = "%PDF-1.7\n1 0 obj".getBytes();

    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private ReportRepository reportRepository;
    @Mock
    private UserRepository userRepository;

    private FakeImageStorageService fakeStorage;
    private ProductServiceImpl productService;
    private Product product;

    @BeforeEach
    void setUp() {
        fakeStorage = new FakeImageStorageService();
        ImageValidator imageValidator = new ImageValidator();
        AfterCommitExecutor afterCommitExecutor = new AfterCommitExecutor();
        DirectTransactionTemplate txTemplate = new DirectTransactionTemplate();

        productService = new ProductServiceImpl(
                productRepository,
                productImageRepository,
                categoryRepository,
                auctionRepository,
                reportRepository,
                userRepository,
                imageValidator,
                fakeStorage,
                afterCommitExecutor,
                txTemplate
        );

        product = Product.builder()
                .id(9L)
                .sellerId(2L)
                .categoryId(1L)
                .title("Bàn phím cơ Keychron")
                .description("Bàn phím custom")
                .condition(ProductCondition.LIKE_NEW)
                .status(ProductStatus.AVAILABLE)
                .createdAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("createProduct: người bán chưa xác minh email -> 403 EMAIL_NOT_VERIFIED, không gọi storage")
    void createProduct_UnverifiedEmail_ThrowsEmailNotVerified() {
        User unverifiedSeller = User.builder().id(2L).emailVerifiedAt(null).build();
        when(userRepository.findById(2L)).thenReturn(Optional.of(unverifiedSeller));
        ProductCreateRequest req = new ProductCreateRequest(1L, "Laptop", "Mô tả", ProductCondition.NEW, null);

        assertThatThrownBy(() -> productService.createProduct(2L, req, List.of(pngFile("1.png"))))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.EMAIL_NOT_VERIFIED);

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("createProduct: tệp .png chứa PDF -> 400 INVALID_IMAGE, không gọi storage")
    void createProduct_PdfDisguisedAsPng_ThrowsInvalidImage() {
        ProductCreateRequest req = new ProductCreateRequest(1L, "Laptop", "Mô tả", ProductCondition.NEW, null);
        MockMultipartFile pdfAsPng = new MockMultipartFile("files", "fake.png", "image/png", FAKE_PDF);

        assertThatThrownBy(() -> productService.createProduct(2L, req, List.of(pdfAsPng)))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.INVALID_IMAGE);

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("createProduct: 6 ảnh -> 400 INVALID_IMAGE, không gọi storage")
    void createProduct_SixImages_ThrowsInvalidImage() {
        ProductCreateRequest req = new ProductCreateRequest(1L, "Laptop", "Mô tả", ProductCondition.NEW, null);
        List<MultipartFile> sixFiles = List.of(
                pngFile("1.png"), pngFile("2.png"), pngFile("3.png"),
                pngFile("4.png"), pngFile("5.png"), pngFile("6.png")
        );

        assertThatThrownBy(() -> productService.createProduct(2L, req, sixFiles))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.INVALID_IMAGE);

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("createProduct: lỗi DB sau upload -> bù trừ xóa toàn bộ asset đã upload")
    void createProduct_DbFailureAfterUpload_CompensatesByDeletingUploadedAssets() {
        ProductCreateRequest req = new ProductCreateRequest(1L, "Laptop", "Mô tả", ProductCondition.NEW, null);
        Category category = Category.builder().id(1L).name("Electronics").slug("electronics").build();

        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(productRepository.save(any(Product.class))).thenThrow(new DataIntegrityViolationException("DB fail"));

        assertThatThrownBy(() -> productService.createProduct(2L, req, List.of(pngFile("1.png"), pngFile("2.png"))))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(fakeStorage.uploadCount()).isEqualTo(2);
        assertThat(fakeStorage.deleteCount()).isEqualTo(2);
        assertThat(fakeStorage.deletedPublicIds()).containsExactlyInAnyOrderElementsOf(fakeStorage.uploadedPublicIds());
    }

    @Test
    @DisplayName("createProduct: thành công với 2 ảnh -> ảnh đầu là isPrimary=true")
    void createProduct_Success_FirstImageIsPrimary() {
        ProductCreateRequest req = new ProductCreateRequest(1L, "Laptop", "Mô tả", ProductCondition.NEW, "Không nên lưu");
        Category category = Category.builder().id(1L).name("Electronics").slug("electronics").build();

        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId(50L);
            return p;
        });
        when(productImageRepository.save(any(ProductImage.class))).thenAnswer(inv -> {
            ProductImage img = inv.getArgument(0);
            img.setId(Boolean.TRUE.equals(img.getIsPrimary()) ? 101L : 102L);
            return img;
        });

        ProductResponse response = productService.createProduct(2L, req, List.of(pngFile("1.png"), pngFile("2.png")));

        assertThat(response.id()).isEqualTo(50L);
        assertThat(response.customCategoryName()).isNull();
        assertThat(response.images()).hasSize(2);
        assertThat(response.images().get(0).isPrimary()).isTrue();
        assertThat(response.images().get(1).isPrimary()).isFalse();
        assertThat(fakeStorage.uploadCount()).isEqualTo(2);
        assertThat(fakeStorage.deleteCount()).isZero();
    }

    @Test
    @DisplayName("createProduct: danh mục Khác với customCategoryName hợp lệ -> trim và lưu đúng")
    void createProduct_SystemOtherCategory_ValidCustomName_TrimsAndSaves() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").isSystem(true).build();
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId(60L);
            return p;
        });
        when(productImageRepository.save(any(ProductImage.class))).thenAnswer(inv -> {
            ProductImage img = inv.getArgument(0);
            img.setId(201L);
            return img;
        });

        ProductCreateRequest req = new ProductCreateRequest(7L, "Đàn bầu", "Mô tả", ProductCondition.GOOD, "  Nhạc   cụ  dân tộc  ");
        ProductResponse res = productService.createProduct(2L, req, List.of(pngFile("1.png")));

        assertThat(res.customCategoryName()).isEqualTo("Nhạc cụ dân tộc");
    }

    @Test
    @DisplayName("createProduct: danh mục Khác thiếu/rỗng/chỉ dấu cách/1 ký tự/>100 ký tự -> 400 đúng ErrorCode và không upload ảnh")
    void createProduct_SystemOtherCategory_InvalidCustomName_Throws400WithoutUpload() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").isSystem(true).build();
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));

        for (String missing : new String[]{null, "", "   "}) {
            ProductCreateRequest req = new ProductCreateRequest(7L, "Đàn bầu", "Mô tả", ProductCondition.GOOD, missing);
            assertThatThrownBy(() -> productService.createProduct(2L, req, List.of(pngFile("1.png"))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(ErrorCode.CUSTOM_CATEGORY_NAME_REQUIRED);
        }

        for (String badLength : new String[]{"A", "x".repeat(101)}) {
            ProductCreateRequest req = new ProductCreateRequest(7L, "Đàn bầu", "Mô tả", ProductCondition.GOOD, badLength);
            assertThatThrownBy(() -> productService.createProduct(2L, req, List.of(pngFile("1.png"))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(ErrorCode.INVALID_CUSTOM_CATEGORY_NAME);
        }

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("updateProduct: đổi từ Khác sang danh mục thường -> ép customCategoryName = null; giữ Khác và bỏ trống -> giữ nguyên tên cũ")
    void updateProduct_CustomCategoryTransitionsAndPartialUpdate() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").isSystem(true).build();
        Category normal = Category.builder().id(1L).name("Đồng hồ").slug("dong-ho").isSystem(false).build();

        product.setCategoryId(7L);
        product.setCustomCategoryName("Nhạc cụ cổ");
        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productImageRepository.findByProductIdOrderByIdAsc(9L)).thenReturn(List.of());
        when(auctionRepository.findFirstByProductIdAndStatusIn(eq(9L), any())).thenReturn(Optional.empty());
        when(auctionRepository.existsByProductId(9L)).thenReturn(false);

        // 1. Giữ Khác, chỉ sửa title (customCategoryName = null trong partial update) -> giữ nguyên "Nhạc cụ cổ"
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));
        ProductResponse partialStay = productService.updateProduct(2L, 9L,
                new ProductUpdateRequest(null, "Tên cập nhật", null, null, null));
        assertThat(partialStay.customCategoryName()).isEqualTo("Nhạc cụ cổ");

        // 2. Giữ Khác nhưng gửi chuỗi rỗng -> 400 CUSTOM_CATEGORY_NAME_REQUIRED
        assertThatThrownBy(() -> productService.updateProduct(2L, 9L,
                new ProductUpdateRequest(7L, null, null, null, "   ")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CUSTOM_CATEGORY_NAME_REQUIRED);

        // 3. Chuyển từ Khác sang danh mục thường -> ép customCategoryName về null dù client gửi kèm chuỗi cũ
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(normal));
        ProductResponse switchedToNormal = productService.updateProduct(2L, 9L,
                new ProductUpdateRequest(1L, null, null, null, "Nhạc cụ cổ"));
        assertThat(switchedToNormal.categoryId()).isEqualTo(1L);
        assertThat(switchedToNormal.customCategoryName()).isNull();
        assertThat(product.getCustomCategoryName()).isNull();

        // 4. Chuyển từ danh mục thường sang Khác mà không gửi customCategoryName -> 400 CUSTOM_CATEGORY_NAME_REQUIRED
        assertThatThrownBy(() -> productService.updateProduct(2L, 9L,
                new ProductUpdateRequest(7L, null, null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CUSTOM_CATEGORY_NAME_REQUIRED);
    }

    @Test
    @DisplayName("createProduct và updateProduct: chặn chọn danh mục cha đang có danh mục con -> 400 CATEGORY_NOT_LEAF")
    void productCategory_ParentWithChildren_ThrowsCategoryNotLeaf() {
        Category parent = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").isSystem(false).build();
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(parent));
        when(categoryRepository.existsByParentId(10L)).thenReturn(true);

        ProductCreateRequest createReq = new ProductCreateRequest(10L, "Laptop", "Mô tả", ProductCondition.NEW, null);
        assertThatThrownBy(() -> productService.createProduct(2L, createReq, List.of(pngFile("1.png"))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_NOT_LEAF);
        assertThat(fakeStorage.uploadCount()).isZero();

        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));
        ProductUpdateRequest updateReq = new ProductUpdateRequest(10L, null, null, null, null);
        assertThatThrownBy(() -> productService.updateProduct(2L, 9L, updateReq))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_NOT_LEAF);
    }

    @Test
    @DisplayName("updateProduct: sản phẩm đang IN_AUCTION -> 409 PRODUCT_NOT_EDITABLE")
    void updateProduct_InAuction_ThrowsProductNotEditable() {
        product.setStatus(ProductStatus.IN_AUCTION);
        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));

        ProductUpdateRequest req = new ProductUpdateRequest(1L, "Tên mới", "Mô tả mới", ProductCondition.NEW, null);

        assertThatThrownBy(() -> productService.updateProduct(2L, 9L, req))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.PRODUCT_NOT_EDITABLE);
    }

    @Test
    @DisplayName("addProductImages: vượt quá 5 ảnh -> 400 INVALID_IMAGE, không upload")
    void addProductImages_ExceedsMax_ThrowsInvalidImage() {
        when(productRepository.findById(9L)).thenReturn(Optional.of(product));
        when(productImageRepository.countByProductId(9L)).thenReturn(5L);

        assertThatThrownBy(() -> productService.addProductImages(2L, 9L, List.of(pngFile("6.png"))))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.INVALID_IMAGE);

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("addProductImages: người khác không phải chủ sở hữu -> 403 FORBIDDEN")
    void addProductImages_NotOwner_ThrowsForbidden() {
        when(productRepository.findById(9L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> productService.addProductImages(999L, 9L, List.of(pngFile("1.png"))))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.FORBIDDEN);

        assertThat(fakeStorage.uploadCount()).isZero();
    }

    @Test
    @DisplayName("addProductImages: thêm ảnh thứ 2 thành công -> isPrimary=false")
    void addProductImages_SubsequentImage_NotPrimary() {
        Category category = Category.builder().id(1L).name("Electronics").slug("electronics").build();
        ProductImage existing = ProductImage.builder()
                .id(201L).productId(9L).imageUrl("https://cdn/1.png").publicId("omnibid/1").isPrimary(true).build();
        when(productRepository.findById(9L)).thenReturn(Optional.of(product));
        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));
        when(productImageRepository.countByProductId(9L)).thenReturn(1L);
        when(productImageRepository.save(any(ProductImage.class))).thenAnswer(inv -> {
            ProductImage img = inv.getArgument(0);
            img.setId(202L);
            return img;
        });
        when(productImageRepository.findByProductIdOrderByIdAsc(9L))
                .thenReturn(List.of(existing, ProductImage.builder()
                        .id(202L).productId(9L).imageUrl("https://cdn/2.png").publicId("omnibid/2").isPrimary(false).build()));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(auctionRepository.findFirstByProductIdAndStatusIn(eq(9L), any())).thenReturn(Optional.empty());
        when(auctionRepository.existsByProductId(9L)).thenReturn(false);

        ProductResponse updated = productService.addProductImages(2L, 9L, List.of(pngFile("2.png")));

        assertThat(updated.images()).hasSize(2);
        assertThat(updated.images().get(1).id()).isEqualTo(202L);
        assertThat(updated.images().get(1).isPrimary()).isFalse();
    }

    @Test
    @DisplayName("deleteProduct: sản phẩm HIDDEN không được phép xóa cứng và không xóa ảnh (MED-02)")
    void deleteProduct_HiddenProduct_ThrowsInvalidStatusAndKeepsImages() {
        product.setStatus(ProductStatus.HIDDEN);
        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> productService.deleteProduct(2L, 9L))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.INVALID_STATUS_TRANSITION);

        verify(productRepository, never()).delete(any());
        verify(productImageRepository, never()).deleteByProductId(any());
        assertThat(fakeStorage.deleteCount()).isZero();
    }

    @Test
    @DisplayName("deleteProduct: sản phẩm có báo cáo vi phạm không được xóa cứng (MED-02)")
    void deleteProduct_WithExistingReport_ThrowsInvalidStatus() {
        when(productRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(product));
        when(auctionRepository.existsByProductId(9L)).thenReturn(false);
        when(reportRepository.existsByReportedProductId(9L)).thenReturn(true);

        assertThatThrownBy(() -> productService.deleteProduct(2L, 9L))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.INVALID_STATUS_TRANSITION);

        verify(productRepository, never()).delete(any());
        assertThat(fakeStorage.deleteCount()).isZero();
    }

    private MockMultipartFile pngFile(String name) {
        return new MockMultipartFile("files", name, "image/png", VALID_PNG);
    }
}
