# Kịch bản kiểm chứng UX với người mua thật (3–5 người)

Tài liệu ngắn dùng để thu thập bằng chứng thật về trải nghiệm Storefront trước khi chốt thêm các thay đổi thẩm mỹ hoặc tính năng mới.

## Chuẩn bị
- **Đối tượng:** 3–5 người từng mua giày online, chưa tham gia làm dự án.
- **Thiết bị:** Tối thiểu 2 người dùng điện thoại (`~390px`) và 2 người dùng laptop.
- **Nguyên tắc:** Không hướng dẫn trước, nhờ người thử nói suy nghĩ thành tiếng (*think aloud*). Ghi lại chỗ ngập ngừng, bấm nhầm hoặc câu hỏi phát sinh.

## 3 tác vụ chính

### Tác vụ 1 — Tìm đôi giày chạy bộ dưới 2 triệu
- **Đề bài:** *"Bạn muốn tìm một đôi giày chạy bộ giá dưới 2.000.000 ₫. Hãy tìm giúp mình vài mẫu phù hợp."*
- **Cần quan sát:**
  - Người dùng chọn ô tìm kiếm, chip danh mục hay hộp *Lọc theo màu & ngân sách* trước?
  - Có bị rối bởi số lượng lựa chọn trên trang chủ không?
  - Có nhận ra thẻ nào đang còn hàng và giá bao nhiêu không?

### Tác vụ 2 — Chọn màu & size trên trang sản phẩm (PDP)
- **Đề bài:** *"Mở một mẫu bạn thấy ưng, chọn màu và size EU của bạn, rồi thêm vào giỏ."*
- **Cần quan sát:**
  - Có thấy ngay giá, chỗ chọn màu, chọn size và nút **Thêm vào giỏ** không cần cuộn sâu không?
  - Khi gặp size hết hàng, có hiểu rõ lý do và biết chuyển sang màu khác không?
  - Dòng chú thích dưới ảnh và mục *Cảm giác mang* có tạo sự tin tưởng hay gây nghi ngờ?

### Tác vụ 3 — Kiểm tra giỏ hàng & chuẩn bị đặt đơn
- **Đề bài:** *"Vào giỏ hàng, chọn hình thức nhận tại cửa hàng hoặc giao hàng và xem tổng tiền cuối cùng."*
- **Cần quan sát:**
  - Người dùng có hiểu vì sao cần đăng nhập / kiểm tra giá trước khi đặt đơn không?
  - Có nắm rõ phí giao hàng, ưu đãi/voucher và nút xóa + hoàn tác không?
  - Trên trang đăng ký, yêu cầu mật khẩu tối thiểu 12 ký tự (kèm bộ đếm `x/12`) có gây khó chịu đáng kể không?

## So sánh thẩm mỹ `soft` (mặc định) vs `?style=proof` (`0px`)
- Mở `/` (mặc định `soft`, nền `#f7f4ee`, bo `4px/6px`) và `/?style=proof` (vuông `0px`, nền `#f2eee5`).
- Hỏi sau khi người thử làm xong 3 tác vụ (để không lệch đánh giá công năng): *"Bạn thấy giao diện nào dễ chịu và khiến bạn muốn mua giày hơn? Vì sao?"*
- Lưu ý: khi quay lại bản mặc định, truy cập `/?style=default` để xóa cờ `sessionStorage`.

## Mẫu ghi nhận nhanh

| Người thử | Thiết bị | Thời gian hoàn thành (T1/T2/T3) | Điểm ngập ngừng | Nhận xét câu chữ | Thích `soft` hay `proof` |
|---|---|---|---|---|---|
| P1 | Mobile | | | | |
| P2 | Mobile | | | | |
| P3 | Desktop | | | | |
| P4 | Desktop | | | | |
| P5 | Tùy chọn | | | | |
