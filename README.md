# AetherisFabric — Dedicated Server Mod

AetherisFabric là mod Fabric chỉ chạy phía server, đồng bộ giao thức handshake v4 với AetherisPaper. Một file JAR duy nhất nhắm tới Minecraft 1.21.4–1.21.11 trên Java 21.

## Phạm vi hỗ trợ
- Minecraft: 1.21.4–1.21.11 (bao gồm cả hai đầu).
- Java: 21.
- Fabric Loader: 0.18.1 trở lên.
- Fabric API: cần cài bản phù hợp với Minecraft đang chạy. CI dùng 0.119.4+1.21.4 và 0.141.7+1.21.11.
- Fabric Loom remap + Mojang mappings; JAR phát hành được remap sang namespace intermediary để hỗ trợ các phiên bản obfuscated trong phạm vi.

CI build JAR một lần từ Minecraft 1.21.11, sau đó cài chính file JAR đó vào dedicated server 1.21.4 và 1.21.11 để smoke-test. Đây là kiểm tra cùng một artifact, không phải build hai JAR khác nhau.

## Build
Yêu cầu JDK 21 và wrapper Gradle 9.6.0.

Linux/macOS: ./gradlew --no-daemon clean build
Windows: gradlew.bat --no-daemon clean build

JAR phát hành: build/libs/AetherisFabric-1.0.0.jar

JAR có hậu tố -dev.jar chỉ dùng trong môi trường phát triển; không cài file đó lên server.

## Cài đặt
1. Cài Fabric Loader và Fabric API đúng phiên bản Minecraft của server.
2. Đặt AetherisFabric-1.0.0.jar vào thư mục mods/.
3. Khởi động server. Aetheris tự tạo config/aetheris/config.properties, config/aetheris/allowlist.properties và cặp khóa Ed25519 trong config/aetheris/keys/.
4. Chạy /aetheris exportkey; sao chép Trust Anchor công khai vào client mod rồi build client tương ứng. Không chia sẻ private key.
5. Cho client vào server để handshake v4 hoàn tất.

Paper và Fabric giữ nguyên các dữ liệu wire quan trọng: channel legendary:challenge, legendary:report, mod ID legendarymod, trust-anchor format và domain separation LegendaryMod-v4-*. Mỗi server có cặp khóa riêng nên client cần Trust Anchor tương ứng với từng server.

## Cấu hình mặc định
Các khóa lưu trong config/aetheris/config.properties:
- handshake.key-id=1
- handshake.timeout-seconds=15
- handshake.heartbeat-minutes=10 (0 để tắt heartbeat)
- handshake.kick-if-missing-client=false
- verification-gate.enabled=true
- verification-gate.revert-on-heartbeat-failure=false
- verification-gate.message-cooldown-seconds=3
- staff.uuids= (UUID nhận cảnh báo)
- bypass.uuids= (UUID bypass Gate)

Allowlist ban đầu cho phép wildcard với minecraft, fabricloader và fabric-api; không tự động wildcard cho legendarymod hoặc các mod bên thứ ba.

## Lệnh
Lệnh yêu cầu quyền quản trị Minecraft (OP level 2):
- /aetheris
- /aetheris reload
- /aetheris info <player>
- /aetheris allow <modid> <sha256|*>
- /aetheris disallow <modid> [sha256|*]
- /aetheris allowall <player>
- /aetheris list
- /aetheris exportkey
- /aetheris staff add|remove <player>
- /aetheris bypass add|remove <player>

Alias /legendary, /lg, /laddon, /modguard được giữ lại.

## Verification Gate
Người chơi ở trạng thái PENDING cho tới khi server giải mã, giải nén và phân tích được báo cáo handshake hợp lệ. Allowlist chỉ tạo cảnh báo staff; mod lạ không tự động làm handshake thất bại.

Gate hiện chặn callback tấn công block/entity, dùng block/entity/item và phá block. Mixin có phạm vi hẹp chặn mở inventory, click/drag/button, creative-slot, drop/drop-all và swap tay phụ. Không chặn chat hoặc mọi lệnh server.

Giới hạn đã biết: pickup item rơi trên mặt đất chưa được chặn; tương tác bucket/mount cần kiểm thử trong game và với mod/plugin cụ thể. Gate không phải packet firewall và không chứng minh client là trung thực.

## Đồng bộ với AetherisPaper
| Chức năng | Paper | Fabric |
|---|---|---|
| Wire protocol | v4 | v4, cùng channel và payload bytes |
| Khóa server | Ed25519 | Cùng định dạng/key ID |
| Allowlist | YAML-backed snapshot | Properties-backed immutable snapshot |
| Cảnh báo staff | Permission + notifier | UUID được cấu hình |
| Verification Gate | Paper events | Fabric callbacks + packet mixins hẹp |
| Quản trị | /aetheris + alias | /aetheris + alias |

## Chưa triển khai
- AntiESP / Entity Occlusion tương đương Paper.
- ContainerGuard / lọc block-entity theo viewer.
- Chặn pickup item rơi trên mặt đất.

Không tuyên bố ba chức năng trên được hỗ trợ ở bản Fabric này. Handshake xác nhận client gửi được báo cáo v4 đúng định dạng, không chứng minh client không bị giả lập. CI build và runtime smoke không thay thế thử nghiệm multiplayer, packet capture hoặc kiểm thử tương tác trong game thật.
