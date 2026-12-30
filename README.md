# AetherisFabric — Dedicated Server Mod

Aetheris là mod Fabric chạy phía SERVER cho Minecraft 26.3 / Java 25. Mod xác minh client bằng handshake mật mã v4, lưu khóa server Ed25519, quản lý allowlist, cảnh báo staff và áp dụng Verification Gate.

AetherisFabric và AetherisPaper dùng chung lõi wire v4. Người chơi có thể dùng cùng một client mod với cả hai nền tảng. Các định danh cũ được giữ nguyên có chủ đích: legendary:challenge, legendary:report, mod ID legendarymod, tên file trust-anchor phía client và domain-separation LegendaryMod-v4-*. Không đổi các chuỗi này nếu chưa nâng cấp đồng thời client.

## Nền tảng
- Minecraft 26.3; Java 25; Fabric Loader 0.20.1; Fabric API 0.170.0+26.3.
- Fabric Loom 1.17.21; Gradle 9.6.0; plugin ID net.fabricmc.fabric-loom.
- Minecraft 26.3 không cần mappings/remap.

## Build
Linux/macOS: ./gradlew clean build
Windows: gradlew.bat clean build
JDK 25 phải được cài trước. Wrapper bootstrap tải đúng Gradle 9.6.0 nếu máy chưa cài Gradle.
JAR đầu ra: build/libs/AetherisFabric-1.0.0.jar. Đặt vào mods/ của dedicated server cùng Fabric Loader và Fabric API. Đây là mod server-side.

## Cài đặt và khóa server
Lần khởi động đầu tạo config/aetheris/keys/server_1_private.key, server_1_public.key, config.properties và allowlist.properties. Không chia sẻ private key. Lệnh /aetheris exportkey in Trust Anchor dạng keyId:base64; dán nguyên dòng vào trust-anchor file của client mod rồi build client. Đổi handshake.key-id cần Trust Anchor tương ứng.

Cấu hình mặc định:
- config-version=1
- handshake.key-id=1
- handshake.timeout-seconds=15
- handshake.heartbeat-minutes=10
- handshake.kick-if-missing-client=false
- verification-gate.enabled=true
- verification-gate.revert-on-heartbeat-failure=false
- verification-gate.message-cooldown-seconds=3
- staff.uuids= (UUID nhận cảnh báo)
- bypass.uuids= (UUID bỏ qua Gate)

Các lệnh quản trị dùng permission mặc định COMMANDS_MODERATOR của Minecraft. **Điều này không tự động bypass Verification Gate**: chỉ UUID trong `bypass.uuids` mới được bỏ qua xác minh. Cảnh báo staff chỉ gửi tới UUID trong `staff.uuids`; có thể quản lý bằng `/aetheris staff add <player>` và `/aetheris staff remove <player>`. UUID bypass dùng `/aetheris bypass add <player>` và `/aetheris bypass remove <player>`.

## Lệnh
Các lệnh quản trị yêu cầu OP level 2:
- /aetheris
- /aetheris reload
- /aetheris info <player>
- /aetheris allow <modid> <sha256|*>
- /aetheris disallow <modid> [sha256|*]
- /aetheris allowall <player>
- /aetheris list [modid]
- /aetheris exportkey
Alias tương thích /legendary được giữ lại.

## Verification Gate
Người chơi mới ở trạng thái PENDING cho tới khi báo cáo handshake v4 được giải mã, giải nén và phân tích thành công. Allowlist chỉ dùng cảnh báo staff; mod chưa allowlist không tự động bị coi là xác minh thất bại.

Gate từ chối Fabric callbacks cho tấn công block/entity, dùng block/entity/item và phá block. Mixin tại `ServerGamePacketListenerImpl` chặn inventory open, click/drag, button, creative-slot, drop/drop-all và swap tay phụ. Mixin giới hạn theo đúng action, không chặn nhầm packet phá block, ngừng dùng item hoặc sprint.

Gate không chặn chat hoặc tất cả lệnh server để tránh khóa nhầm lệnh đăng nhập/quản trị. Pickup item rơi trên mặt đất chưa được chặn trong phạm vi này vì chưa có callback cancellable phù hợp đang được sử dụng. Bucket và mount được kiểm soát thông qua callback tương tác item/block/entity, nhưng vẫn cần xác minh trong game với từng mod/plugin. Thông báo Gate có cooldown.

## Ánh xạ Paper → Fabric
| Paper | Fabric 26.3 | Ghi chú |
|---|---|---|
| Handshake v4 | Custom Payload Networking | Channel và payload bytes giữ nguyên |
| ServerKeyStore | Java Ed25519 key store | Định dạng keyId dùng chung |
| AllowlistManager | AllowlistStore | Properties, snapshot bất biến |
| StaffNotifier | Configured UUIDs | Không có Bukkit permission manager mặc định; command permission độc lập với bypass |
| VerificationGateListener | Fabric interaction events | Dùng event khi có |
| InventoryClick/Drag | Mixin packet handlers | Không có cancellable event tương đương |
| /legendary | /aetheris + /legendary alias | OP level 2 |
| Config | config/aetheris/*.properties | Không thêm thư viện cấu hình |

## Chưa triển khai trong đợt này
- AntiESP / Entity Occlusion: Fabric không có API tương đương trực tiếp Paper PlayerTrackEntityEvent/hideEntity. Mixin vào tracker có rủi ro tương thích cao; cần thiết kế viewer-specific và benchmark trước khi bật.
- ContainerGuard: che block entity/container theo viewer cần đồng bộ block update, chunk resend và packet state. Mixin/packet rewrite có rủi ro lộ dữ liệu hoặc client desync; đề xuất tách module riêng và kiểm thử client thật.

## Giới hạn bảo mật
Handshake chứng minh client đã gửi báo cáo đúng cấu trúc với khóa phiên v4; nó không chứng minh client trung thực. Client tùy chỉnh vẫn có thể giả lập báo cáo. Allowlist phát hiện mod/hash lạ để staff xem xét, không phải anti-cheat tuyệt đối. Không bảo đảm loại bỏ mọi X-ray, ESP hoặc exploit.

CI chạy `./gradlew clean build`, kiểm tra protocol vectors v4 dùng chung, rồi khởi động dedicated server. Cần thử thêm trong game thật: bucket, mount, pickup item rơi, mở/click/drag inventory, drop/swap, cấp/thu UUID bypass khi đang online và kết nối cùng client với từng server Paper/Fabric. Mỗi server có cặp khóa riêng; client phải tin cậy public Trust Anchor của từng server.
