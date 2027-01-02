package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ChatImageValidator;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.dto.chat.ChatConversationsResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.dto.storage.StoredImage;
import com.omnibid.entity.ChatAttachment;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.Product;
import com.omnibid.entity.SupportChatMessage;
import com.omnibid.entity.SupportConversation;
import com.omnibid.entity.User;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.SupportChatSenderRole;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.ChatAttachmentRepository;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.SupportChatMessageRepository;
import com.omnibid.repository.SupportConversationRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.impl.ChatAttachmentServiceImpl;
import com.omnibid.service.impl.ChatConversationServiceImpl;
import com.omnibid.service.impl.OrderChatServiceImpl;
import com.omnibid.service.impl.SupportChatServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatAttachmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    };
    private static final byte[] JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10
    };

    @Mock private ChatAttachmentRepository chatAttachmentRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;
    @Mock private ImageStorageService imageStorageService;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private OrderChatMessageRepository orderChatMessageRepository;
    @Mock private SupportConversationRepository supportConversationRepository;
    @Mock private SupportChatMessageRepository supportChatMessageRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationService notificationService;
    @Mock private OrderChatWebSocketPublisher orderWsPublisher;
    @Mock private SupportChatWebSocketPublisher supportWsPublisher;
    @Mock private ProductRepository productRepository;
    @Mock private ProductImageRepository productImageRepository;

    private ChatAttachmentServiceImpl attachmentService;
    private OrderChatServiceImpl orderChatService;
    private SupportChatServiceImpl supportChatService;
    private ChatConversationServiceImpl conversationService;

    private CurrentUser buyer;
    private CurrentUser seller;
    private CurrentUser outsider;
    private CurrentUser admin;

    @BeforeEach
    void setUp() {
        AppProperties appProperties = new AppProperties();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        lenient().when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(org.mockito.Mockito.mock(TransactionStatus.class));
        });

        attachmentService = new ChatAttachmentServiceImpl(
                chatAttachmentRepository,
                orderRepository,
                userRepository,
                new OrderAccessPolicy(),
                new ChatImageValidator(),
                imageStorageService,
                transactionTemplate,
                appProperties
        );
        orderChatService = new OrderChatServiceImpl(
                orderRepository, orderChatMessageRepository, userRepository,
                notificationRepository, new OrderAccessPolicy(), notificationService,
                orderWsPublisher, attachmentService, appProperties, clock
        );
        supportChatService = new SupportChatServiceImpl(
                supportConversationRepository, supportChatMessageRepository, userRepository,
                notificationRepository, notificationService, supportWsPublisher,
                attachmentService, appProperties, clock
        );
        conversationService = new ChatConversationServiceImpl(
                orderRepository, orderChatMessageRepository, productRepository,
                productImageRepository, userRepository, attachmentService, appProperties
        );

        buyer = new CurrentUser(10L, false);
        seller = new CurrentUser(20L, false);
        outsider = new CurrentUser(30L, false);
        admin = new CurrentUser(1L, true);
    }

    @Test
    @DisplayName("Upload chặn file > 10MB (413), chặn .svg/.pdf/double-ext/magic bytes giả (400) trước khi gọi Cloudinary")
    void uploadImage_RejectsOversizeAndUnsupportedFiles() {
        Order openOrder = Order.builder().id(5L).buyerId(10L).sellerId(20L).status(OrderStatus.PAID).build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(openOrder));

        MockMultipartFile tooLarge = new MockMultipartFile(
                "file", "big.png", "image/png", new byte[10 * 1024 * 1024 + 1]
        );
        assertThatThrownBy(() -> attachmentService.uploadImage(buyer, ChatAttachmentScope.ORDER, 5L, tooLarge))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.CHAT_ATTACHMENT_TOO_LARGE);

        MockMultipartFile svgFile = new MockMultipartFile(
                "file", "xss.svg", "image/svg+xml", "<svg onload=alert(1)/>".getBytes(StandardCharsets.UTF_8)
        );
        MockMultipartFile pdfFile = new MockMultipartFile(
                "file", "doc.pdf", "application/pdf", "%PDF-1.7".getBytes(StandardCharsets.UTF_8)
        );
        MockMultipartFile doubleExt = new MockMultipartFile(
                "file", "evil.svg.png", "image/png", PNG_BYTES
        );
        MockMultipartFile fakeMagic = new MockMultipartFile(
                "file", "fake.png", "image/png", "NOT_A_REAL_PNG_FILE".getBytes(StandardCharsets.UTF_8)
        );

        for (MockMultipartFile bad : List.of(svgFile, pdfFile, doubleExt, fakeMagic)) {
            assertThatThrownBy(() -> attachmentService.uploadImage(buyer, ChatAttachmentScope.ORDER, 5L, bad))
                    .isInstanceOf(BusinessException.class)
                    .extracting("code").isEqualTo(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE);
        }
        verify(imageStorageService, never()).upload(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Upload kiểm tra quyền ORDER/SUPPORT/ADMIN trước khi upload và trả ChatAttachmentResponse đầy đủ")
    void uploadImage_EnforcesPermissionsAndUploadsToCloudinary() {
        Order openOrder = Order.builder().id(5L).buyerId(10L).sellerId(20L).status(OrderStatus.PAID).build();
        Order closedOrder = Order.builder().id(6L).buyerId(10L).sellerId(20L).status(OrderStatus.COMPLETED).build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(openOrder));
        when(orderRepository.findById(6L)).thenReturn(Optional.of(closedOrder));

        MockMultipartFile validPng = new MockMultipartFile("file", "../folder/photo.png", "image/png", PNG_BYTES);

        assertThatThrownBy(() -> attachmentService.uploadImage(admin, ChatAttachmentScope.ORDER, 5L, validPng))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.ORDER_CHAT_ADMIN_READ_ONLY);
        assertThatThrownBy(() -> attachmentService.uploadImage(outsider, ChatAttachmentScope.ORDER, 5L, validPng))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> attachmentService.uploadImage(buyer, ChatAttachmentScope.ORDER, 6L, validPng))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.ORDER_CHAT_CLOSED);
        assertThatThrownBy(() -> attachmentService.uploadImage(buyer, ChatAttachmentScope.SUPPORT, 20L, validPng))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> attachmentService.uploadImage(admin, ChatAttachmentScope.SUPPORT, 1L, validPng))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        when(imageStorageService.upload(eq(PNG_BYTES), eq("omnibid/chat/order"), anyString()))
                .thenReturn(new StoredImage("https://res.cloudinary.com/demo/image/upload/omnibid/chat/order/u1.png",
                        "omnibid/chat/order/u1", 1024, 768));
        when(chatAttachmentRepository.saveAndFlush(any(ChatAttachment.class))).thenAnswer(inv -> {
            ChatAttachment att = inv.getArgument(0);
            att.setId(901L);
            att.setCreatedAt(NOW);
            return att;
        });

        ChatAttachmentResponse res = attachmentService.uploadImage(buyer, ChatAttachmentScope.ORDER, 5L, validPng);
        assertThat(res.id()).isEqualTo(901L);
        assertThat(res.scope()).isEqualTo(ChatAttachmentScope.ORDER);
        assertThat(res.targetId()).isEqualTo(5L);
        assertThat(res.originalFilename()).isEqualTo("photo.png");
        assertThat(res.contentType()).isEqualTo("image/png");
        assertThat(res.width()).isEqualTo(1024);
        assertThat(res.height()).isEqualTo(768);
    }

    @Test
    @DisplayName("Gửi tin chỉ có ảnh thành công, chặn gắn ảnh người khác/đã gắn/tin rỗng hoàn toàn, và batch load avatarUrl + attachments")
    void sendImageOnlyMessage_GuardsInvalidAttachmentsAndReturnsAvatarsAndPreviews() {
        Order openOrder = Order.builder().id(5L).productId(55L).buyerId(10L).sellerId(20L)
                .status(OrderStatus.PAID).createdAt(NOW).build();
        User buyerUser = User.builder().id(10L).fullName("Buyer A").avatarUrl("https://cdn/buyer.jpg")
                .role(UserRole.USER).status(UserStatus.ACTIVE).build();
        User sellerUser = User.builder().id(20L).fullName("Seller B").avatarUrl("https://cdn/seller.jpg")
                .role(UserRole.USER).status(UserStatus.ACTIVE).build();

        when(orderRepository.findById(5L)).thenReturn(Optional.of(openOrder));
        when(userRepository.findAllById(anyCollection())).thenReturn(List.of(buyerUser, sellerUser));

        // Completely empty message rejected
        assertThatThrownBy(() -> orderChatService.sendMessage(buyer, 5L, new SendOrderChatMessageRequest("   ", List.of())))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Foreign / already-attached attachment rejected
        ChatAttachment foreignAtt = ChatAttachment.builder()
                .id(77L).scope(ChatAttachmentScope.ORDER).targetId(5L).uploaderId(20L)
                .url("https://cdn/x.jpg").originalFilename("x.jpg").contentType("image/jpeg").fileSizeBytes(100).build();
        ChatAttachment usedAtt = ChatAttachment.builder()
                .id(78L).scope(ChatAttachmentScope.ORDER).targetId(5L).uploaderId(10L).orderChatMessageId(999L)
                .url("https://cdn/y.jpg").originalFilename("y.jpg").contentType("image/jpeg").fileSizeBytes(100).build();
        when(orderChatMessageRepository.saveAndFlush(any(OrderChatMessage.class))).thenAnswer(inv -> {
            OrderChatMessage m = inv.getArgument(0);
            m.setId(300L);
            m.setCreatedAt(NOW);
            return m;
        });

        when(chatAttachmentRepository.findByIdIn(anyCollection())).thenReturn(List.of(foreignAtt));
        assertThatThrownBy(() -> orderChatService.sendMessage(buyer, 5L, new SendOrderChatMessageRequest("", List.of(77L))))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.CHAT_ATTACHMENT_INVALID_STATE);

        when(chatAttachmentRepository.findByIdIn(anyCollection())).thenReturn(List.of(usedAtt));
        assertThatThrownBy(() -> orderChatService.sendMessage(buyer, 5L, new SendOrderChatMessageRequest("", List.of(78L))))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.CHAT_ATTACHMENT_INVALID_STATE);

        // Image-only send succeeds
        ChatAttachment ownAtt = ChatAttachment.builder()
                .id(79L).scope(ChatAttachmentScope.ORDER).targetId(5L).uploaderId(10L)
                .publicId("omnibid/chat/order/k").url("https://cdn/k.jpg").originalFilename("k.jpg")
                .contentType("image/jpeg").fileSizeBytes(JPEG_BYTES.length).width(640).height(480).createdAt(NOW).build();
        when(chatAttachmentRepository.findByIdIn(anyCollection())).thenReturn(List.of(ownAtt));
        when(notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(any(), any(), any(), any()))
                .thenReturn(false);

        OrderChatMessageResponse sent = orderChatService.sendMessage(
                buyer, 5L, new SendOrderChatMessageRequest("", List.of(79L))
        );
        assertThat(sent.content()).isEmpty();
        assertThat(sent.senderAvatarUrl()).isEqualTo("https://cdn/buyer.jpg");
        assertThat(sent.attachments()).hasSize(1);
        assertThat(sent.attachments().get(0).id()).isEqualTo(79L);
        assertThat(ownAtt.getOrderChatMessageId()).isEqualTo(300L);

        // Batch load in OrderChatResponse + ChatConversationsResponse preview "[Hình ảnh]"
        OrderChatMessage savedMsg = OrderChatMessage.builder()
                .id(300L).orderId(5L).senderId(10L).content("").createdAt(NOW).build();
        when(orderChatMessageRepository.findLatestByOrderId(eq(5L), any(Pageable.class))).thenReturn(List.of(savedMsg));
        when(orderChatMessageRepository.countByOrderId(5L)).thenReturn(1L);
        when(orderChatMessageRepository.countByOrderIdAndSenderIdNotAndReadAtIsNull(5L, 10L)).thenReturn(0L);
        when(chatAttachmentRepository.findByOrderChatMessageIdInOrderByIdAsc(List.of(300L))).thenReturn(List.of(ownAtt));

        OrderChatResponse thread = orderChatService.getMessages(buyer, 5L, null, 20);
        assertThat(thread.buyerAvatarUrl()).isEqualTo("https://cdn/buyer.jpg");
        assertThat(thread.sellerAvatarUrl()).isEqualTo("https://cdn/seller.jpg");
        assertThat(thread.messages().get(0).attachments()).hasSize(1);

        when(orderRepository.findChatEligibleOrdersByUserId(eq(10L), any())).thenReturn(List.of(openOrder));
        when(orderChatMessageRepository.findLatestMessageIdsByOrderIds(any())).thenReturn(List.<Object[]>of(new Object[]{5L, 300L}));
        when(orderChatMessageRepository.findAllById(any())).thenReturn(List.of(savedMsg));
        when(orderChatMessageRepository.countUnreadByOrderIds(any(), eq(10L))).thenReturn(List.of());
        when(productRepository.findAllById(any())).thenReturn(List.of(Product.builder().id(55L).title("Đồng hồ").build()));
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of());
        when(chatAttachmentRepository.countByOrderChatMessageIdIn(List.of(300L)))
                .thenReturn(List.<Object[]>of(new Object[]{300L, 1L}));

        ChatConversationsResponse convs = conversationService.getMyConversations(10L, "all", 30);
        assertThat(convs.conversations()).hasSize(1);
        assertThat(convs.conversations().get(0).counterpartyAvatarUrl()).isEqualTo("https://cdn/seller.jpg");
        assertThat(convs.conversations().get(0).lastMessageContent()).isEqualTo("[Hình ảnh]");

        // Support chat image-only send + avatarUrl
        SupportConversation supportConv = SupportConversation.builder().id(80L).userId(10L).createdAt(NOW).build();
        ChatAttachment supportAtt = ChatAttachment.builder()
                .id(88L).scope(ChatAttachmentScope.SUPPORT).targetId(10L).uploaderId(10L)
                .publicId("omnibid/chat/support/s").url("https://cdn/s.png").originalFilename("s.png")
                .contentType("image/png").fileSizeBytes(PNG_BYTES.length).createdAt(NOW).build();
        when(userRepository.findById(10L)).thenReturn(Optional.of(buyerUser));
        when(supportConversationRepository.findByUserId(10L)).thenReturn(Optional.of(supportConv));
        when(supportChatMessageRepository.saveAndFlush(any(SupportChatMessage.class))).thenAnswer(inv -> {
            SupportChatMessage m = inv.getArgument(0);
            m.setId(400L);
            m.setCreatedAt(NOW);
            return m;
        });
        when(chatAttachmentRepository.findByIdIn(anyCollection())).thenReturn(List.of(supportAtt));
        when(userRepository.findByRoleAndStatus(UserRole.ADMIN, UserStatus.ACTIVE)).thenReturn(List.of());

        SupportChatMessageResponse supportSent = supportChatService.sendMyMessage(
                buyer, new SendSupportChatMessageRequest("", List.of(88L))
        );
        assertThat(supportSent.senderAvatarUrl()).isEqualTo("https://cdn/buyer.jpg");
        assertThat(supportSent.attachments()).hasSize(1);
        assertThat(supportAtt.getSupportChatMessageId()).isEqualTo(400L);

        when(supportChatMessageRepository.findLatestByConversationId(eq(80L), any(Pageable.class)))
                .thenReturn(List.of(SupportChatMessage.builder()
                        .id(400L).conversationId(80L).senderId(10L).senderRole(SupportChatSenderRole.USER)
                        .content("").createdAt(NOW).build()));
        when(chatAttachmentRepository.findBySupportChatMessageIdInOrderByIdAsc(List.of(400L)))
                .thenReturn(List.of(supportAtt));
        SupportChatThreadResponse supportThread = supportChatService.getMyThread(buyer, null, 20);
        assertThat(supportThread.userAvatarUrl()).isEqualTo("https://cdn/buyer.jpg");
        assertThat(supportThread.messages().get(0).attachments()).hasSize(1);
    }
}
