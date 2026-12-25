# Rà soát tích hợp AI và banner demo

Ngày 01/12/2026

## Phân loại và mẫu giày tiêu biểu

| Mẫu | Dữ liệu danh mục | Phối cảnh banner |
| --- | --- | --- |
| Lite Runner xám trắng | Running. Thân dệt kim, đế trắng có rãnh gập. | Chạy trên đường nhựa ven sông, với lan can và đường chân trời thành phố. |
| Form Trainer đen cát | Running. Thân lưới, đế màu cát. Công dụng đã khai báo là `ROAD_RUNNING` và bề mặt là `ROAD_TRACK`. | Chạy trên đường piste đỏ có vạch làn trắng và sân cỏ. |
| Daily Canvas be navy | Canvas, dùng hằng ngày. Thân vải, đế cao su sáng và gót xanh navy. | Đi bộ trên vỉa hè lát đá, mặc jeans, cạnh quán cà phê. |

Seed demo chuyển Form Trainer từ Training sang Running để khớp mô tả có sẵn. Bài kiểm thử SQL Server mô phỏng hàng cũ còn mang nhãn Training, chạy seed lại và xác nhận danh mục Running cùng bộ thuộc tính đường nhựa/đường piste. Hồ sơ cỡ và lịch sử bán được kiểm tra trong cùng kịch bản. [Seed](../backend/src/main/java/com/shoecommerce/demo/DemoDataBootstrap.java) · [SQL integration test](../backend/src/test/java/com/shoecommerce/demo/DemoDataBootstrapExternalIT.java)

## Đối chiếu banner

Hai công cụ nhận cùng ba ảnh tham chiếu và cùng brief 16:9. Brief yêu cầu ba ô ảnh ngang, phối cảnh thấp nhìn chéo bên, từng đôi thấy rõ mũi và gót, giữ màu và vật liệu nhận diện, đủ hậu cảnh để hiểu cách dùng và để phần chữ cho giao diện.

| Bản | Quan sát |
| --- | --- |
| Gemini A | Ba bối cảnh rõ. Hai mẫu chạy tạo dáng nghiêng về trái. Mũi và gót cả ba mẫu đều trong khung. Đường ven sông ít chiều sâu hơn bản B, nhưng thấy rõ vạch cua ở sân chạy. |
| Gemini B | Đường ven sông có điểm tụ rõ. Sân chạy và quán cà phê dễ nhận ra. Ba mẫu nhìn cùng hướng, bố cục liền mạch. Daily Canvas trông sáng hơn ảnh tham chiếu. Đây là bản Gemini ưu tiên. |
| ImageGen | Mẫu giày lớn hơn trong cả ba ô. Thấy rõ thân dệt kim và đế trắng của Lite Runner, các mảng lưới và đế cát của Form Trainer, cùng miếng gót xanh navy của Daily Canvas. Không gian ven sông, đường piste và quán cà phê đều đọc được ngay. Đây là bản đề xuất cho banner ngang. |

Khi đưa banner vào trang, giữ cả ba ô trên khung ngang và dùng chữ VI/EN bằng HTML. Ở khung dọc hẹp, dùng từng cảnh với tên mẫu riêng để mép ảnh không làm mất hai mẫu bên ngoài. Các bản đang ở bước duyệt nội dung. Hai bản Gemini xem được trong cuộc trò chuyện gốc. Nút tải ảnh gốc trong trình duyệt tích hợp chưa trả về tệp. [Gemini A và B](https://gemini.google.com/app/5f7960d69c615ffd?pli=1) · [ImageGen](../artifacts/shopper-review-20261201/banner-three-use-cases-imagegen.png) · [Hướng dẫn Gemini Apps](https://support.google.com/gemini/answer/14286560?co=GENIE.PlatformDesktop&hl=en)

## Tích hợp AI trong ứng dụng

| Luồng | Triển khai và dữ liệu | Phạm vi đã kiểm chứng |
| --- | --- | --- |
| Khách chọn cỡ quen dùng | Vue dùng hồ sơ cỡ EU, độ rộng và phom từ danh mục để đưa ra điểm bắt đầu. | Luồng sử dụng quy tắc cố định và khách có thể chọn cỡ trực tiếp. [Fit Assistant](../frontend/src/components/FitAssistant.vue) |
| Khách đo qua ảnh bàn chân và giấy A4 | `POST /api/v1/storefront/products/{id}/fit-analysis` chạy CV cổ điển bằng Java trên backend. Dùng tờ A4 để hiệu chỉnh phối cảnh, tính kích thước rồi đối chiếu hồ sơ của mẫu giày. Ảnh được xử lý trong yêu cầu. | Có test ảnh tổng hợp, trường hợp yêu cầu chụp lại và bộ kiểm tra mapping sang cỡ EU. Độ bền với ảnh camera thực tế vẫn cần đánh giá. [ADR-0028](ADR/0028-ai-assisted-shoe-fitting.md) · [Đánh giá ảnh và cỡ](AI_FITTING_EVALUATION.md) |
| Khách gửi ảnh để phối đồ | `POST /api/v1/storefront/products/{id}/styling-check` dùng adapter Chat Completions tương thích OpenAI. Cấu hình mặc định trỏ DeepSeek Flash và tắt tính năng. UI cần người dùng bấm xác nhận, nén ảnh JPEG/PNG với giới hạn 2 MiB và hủy yêu cầu khi đóng. Backend gửi ảnh, thông tin mẫu đang xem và tối đa 12 ứng viên từ danh mục công khai. Kết quả tối đa hai gợi ý thay thế và lọc theo danh sách ứng viên của backend. | Adapter có test hợp đồng nội bộ và luồng lỗi. Tài liệu DeepSeek xác nhận mô hình hiện nhận ảnh base64. Tương thích cấu hình thực tế, độ trễ và hành vi của nhà cung cấp khi nhận ảnh còn chờ chạy thử bằng ảnh demo. [Adapter](../backend/src/main/java/com/shoecommerce/styling/OpenAiCompatibleStylingAssistant.java) · [DeepSeek Vision](https://api-docs.deepseek.com/guides/vision/) |
| Quản lý nội dung storefront | `/operations/storefront` có gợi ý nội dung và diễn giải yêu cầu thành bộ lọc đã định nghĩa. Backend yêu cầu `STOREFRONT_MANAGE`, dùng OpenAI Responses API, `store=false`, JSON Schema chặt và dữ liệu danh mục tối thiểu. Quản lý xem trước, áp dụng vào bản nháp, rồi dùng thao tác lưu và xuất bản sẵn có. | Tính năng mặc định tắt. 10 bài kiểm thử adapter đã đạt trong lần chạy này. Gọi nhà cung cấp thật là hạng mục đang chờ ở REQ-AI-003. [ADR-0042](ADR/0042-openai-manager-merchandising-assistance.md) · [Giao diện quản lý](../frontend/src/views/StorefrontManagementView.vue) |
| Tạo ảnh banner | Gemini web và ImageGen tạo tệp ảnh demo để duyệt. Storefront có luồng quản lý và xuất bản nội dung riêng. | Hai bản Gemini và một bản ImageGen được kiểm tra trực quan. Công việc này diễn ra ngoài ứng dụng, độc lập với tích hợp AI runtime. |

## Các điểm cần duyệt trước khi bật AI phối đồ

1. **Phạm vi dữ liệu và nhà cung cấp.** Tìm thấy cấu hình, adapter và test phối đồ trong checkout hiện tại. Chưa tìm thấy ADR chấp nhận việc gửi ảnh khách sang nhà cung cấp bên ngoài cho luồng này. Cần duyệt nhà cung cấp, mục đích, lưu giữ/xóa ảnh và nội dung giải thích trước khi gửi. `store=false` trong request là một trường cấu hình, còn cách nhà cung cấp xử lý và lưu dữ liệu cần được kiểm tra theo điều khoản áp dụng. [Chiến lược AI](AI_STRATEGY.md) · [Cấu hình](../backend/src/main/resources/application.yml)
2. **Trạng thái tắt và ngân sách gọi.** Nút phối đồ vẫn hiển thị khi cấu hình đang tắt. Sau bước chọn ảnh và xác nhận, khách mới nhận trạng thái không khả dụng. API cho phép khách vãng lai, giới hạn hai lượt đồng thời trên mỗi tiến trình. Khi bật tính năng cần duyệt kiểm tra trạng thái trước khi chọn ảnh và hạn mức yêu cầu theo thời gian để kiểm soát chi phí. [UI](../frontend/src/components/FitAssistant.vue) · [Quyền truy cập HTTP](../backend/src/main/java/com/shoecommerce/identity/SecurityConfiguration.java) · [Styling service](../backend/src/main/java/com/shoecommerce/styling/StylingService.java)
3. **Chạy thử có kiểm soát.** Dùng ảnh mô phỏng, kiểm tra một phản hồi hợp lệ, phản hồi lỗi/hết thời gian, gợi ý chỉ đến sản phẩm trong danh mục và luồng mua tiếp được khi provider gặp sự cố. Review quản lý qua chuỗi gợi ý → xem trước → áp dụng → lưu/xuất bản để kiểm tra từng bước phân quyền. Thanh toán, giá và tồn kho vẫn do các dịch vụ thương mại tính.

Lần chạy này đạt 138 kiểm thử đơn vị backend và 2 kiểm thử tích hợp seed SQL Server. Kết quả được ghi riêng với các bài kiểm tra provider thật. [Log kiểm thử](../artifacts/shopper-review-20261201/campaign-classification-test.log)

### Cập nhật kiểm soát ảnh phối đồ

Backend nhận một JPEG hoặc PNG dạng nhị phân và chặn query, JSON, multipart hoặc URL ảnh. Mỗi ảnh giới hạn 2 MiB và 2048 px mỗi cạnh. Ảnh được giải mã và tạo lại thành JPEG tối đa 768 px mỗi cạnh trước khi chuyển cho adapter. Payload nhà cung cấp gồm ảnh, hướng dẫn cố định, ngôn ngữ VI/EN đã chuẩn hóa và ngữ cảnh danh mục do backend chọn. Giá và hồ sơ cỡ đã được bỏ khỏi payload phối đồ. Mỗi tiến trình giới hạn 5 yêu cầu/phút/IP, 30 yêu cầu/phút tổng cộng và 2 lượt phân tích đồng thời. Các kiểm soát này bảo vệ đường nhận ảnh, còn việc bật nhà cung cấp và chính sách xử lý ảnh vẫn thuộc đợt duyệt riêng. [Hợp đồng HTTP](API/COMMERCE.md) · [Hướng dẫn nhận tệp OWASP](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html)

### Thử suy luận thật qua Codex CLI

Một ảnh phối đồ demo đi qua endpoint Spring, được chuẩn hóa thành JPEG 44.458 byte và chuyển qua cầu HTTP localhost đến Codex CLI đã đăng nhập. API ứng dụng trả HTTP 200 và `ANALYZED`. Form Trainer nhận đánh giá `MEDIUM`, kèm ba lý do và hai mẫu gợi ý hợp lệ trong danh mục là Studio Low và Daily Canvas. Lượt suy luận qua CLI mất 13,5 giây với thời gian chờ 95 giây riêng cho lần thử. Cấu hình thông thường là 10 giây. API DeepSeek trực tiếp trả 401 ở bước xác thực danh sách model, nên khả năng suy luận trực tiếp của DeepSeek vẫn chưa được xác minh. Cầu thử đã dừng sau lượt đo. [Kết quả JSON](../artifacts/shopper-review-20261201/styling-real-codex-report.json)

### Đo thời gian và thử ngưỡng chờ ngày 02/12/2026

Trình duyệt đo chuẩn bị ảnh, chờ HTTP và tổng thời gian từ lúc gửi tới lúc giao diện cập nhật. Backend ghi thời gian đọc body tại servlet, chuẩn hóa ảnh, đọc danh mục, gọi adapter và tổng thời gian xử lý nghiệp vụ. Log chỉ thêm thời gian và mã kết quả vào mã tương quan có sẵn.

Bật `STYLING_AI_DEEPSEEK_DISABLE_THINKING=true` trong lượt demo để gửi `thinking: {"type":"disabled"}` với `deepseek-flash`. Mặc định cờ tắt. Kiểm thử adapter xác nhận cả hai dạng payload. Trên Chromium với upstream giả lập, hai lượt thành công mất 604 ms (VI) và 319 ms (EN). Lượt cố ý trì hoãn trả `TIMEOUT` sau 10.118 ms từ lúc gửi, rồi khách vẫn mở được luồng chọn cỡ quen dùng.

Tại lần thử này, DeepSeek trả 401 khi gọi không có khóa và tiến trình chưa có `STYLING_AI_API_KEY` hoặc `DEEPSEEK_API_KEY`. Kịch bản đo có chế độ `baseline` và `non-thinking` để chạy trực tiếp với cùng hai ảnh demo khi có khóa. Đây là bước thử ban đầu, cần thêm mẫu trước khi đánh giá p50/p95 và chất lượng thực. [Kết quả giả lập](../artifacts/shopper-review-20261201/styling-timing-mock-report.json) · [Kịch bản thử](../artifacts/shopper-review-20261201/verify-styling-timing.mjs)

### So sánh tạm với ChatGPT ngày 02/12/2026

Trên demo cô lập, chuyển adapter tạm qua cầu localhost đến ChatGPT bằng Codex CLI đã đăng nhập. Dùng lại hai ảnh tổng hợp, cùng mẫu Form Trainer và cùng luồng tải ảnh trên Chromium. Cả hai lượt với thời gian chờ backend 18 giây đều trả `TIMEOUT`. [Lượt 18 giây](../artifacts/shopper-review-20261201/styling-timing-chatgpt-report.json)

Lượt đọc nội dung đặt ngưỡng riêng 45 giây ở backend, 50 giây ở trình duyệt, với suy luận `low` và JSON Schema tại CLI. Phản hồi VI hoàn tất sau 20,21 giây và EN sau 19,28 giây tính từ bấm gửi. Phần gọi adapter chiếm 19,74 và 19,10 giây. Cả hai trả `ANALYZED` và hai gợi ý đi qua kiểm tra danh mục. Ảnh jeans được nhận diện đúng và dẫn đến Court Classic/Daily Canvas. Ảnh chạy được nhận diện đúng trang phục, nhưng lời giải thích dùng tông xám của đôi đang mang trong ảnh để lý giải độ phù hợp của Form Trainer đen cát. Mức phù hợp của ảnh jeans lần này là `LOW`, còn lượt Codex trước cho `MEDIUM`. Hai mẫu đủ để phát hiện điểm cần review, chưa đủ để kết luận độ ổn định hoặc p50/p95. [Nội dung và số đo lượt thành công](../artifacts/shopper-review-20261201/styling-timing-chatgpt-relaxed-report.json)

### Thử model nhanh hơn ngày 02/12/2026

Phiên Codex trả lỗi nhà cung cấp với GPT-5.4 mini ở cả `none` và `low`. Danh mục model trực tuyến của tài khoản hiển thị GPT-5.6 Luna với ảnh đầu vào và `low` là mức thấp nhất được liệt kê. Giữ nguyên hai ảnh, Form Trainer, JSON Schema và ngưỡng thử. Luna `low` trả `ANALYZED` sau 17,78 giây với ảnh jeans VI và 22,39 giây với ảnh chạy EN. So với lượt trước, mẫu VI giảm 2,43 giây và mẫu EN tăng 3,11 giây. Phản hồi vẫn nhầm tông giày xám trong ảnh chạy với mẫu đang đánh giá. [Kết quả Luna](../artifacts/shopper-review-20261201/styling-timing-chatgpt-fast-gpt-5.6-luna-low-report.json)

## Gemini Web với prompt hiện tại

Thử trên Gemini Web bằng hai cuộc trò chuyện tạm thời độc lập, chế độ 4 Hydrogen với mức tư duy Thấp. Dùng hai ảnh demo gốc và nội dung system prompt, ngữ cảnh Form Trainer cùng danh sách ứng viên lấy từ hai request của storefront. Gemini Web nhận các phần văn bản trong cùng một tin nhắn; thời gian tính từ thao tác gửi sau khi ảnh đã tải lên. Mốc Luna là thời gian từ bấm gửi đến UI storefront, nên hai đường đo chưa đủ để so độ trễ nhà cung cấp.

| Ảnh demo | Gemini Web | Luna trên storefront |
| --- | --- | --- |
| Jeans (VI) | Đã thấy JSON ở mốc khoảng 16 giây. HIGH, gợi ý Daily Canvas và Court Classic. | 17,777 giây. MEDIUM, cùng hai gợi ý. |
| Đồ chạy bộ (EN) | Chưa có phản hồi sau 63,2 giây. Thử lại ở tab hiển thị, vẫn chưa có phản hồi sau 54,7 giây. | 22,388 giây. HIGH. |

JSON tiếng Việt đọc được và cả hai mã gợi ý thuộc danh mục gửi lên. Lời khuyên xắn một nếp gấu quần có thể áp dụng ngay. Ba lý do còn chung và lặp ý về vẻ thể thao. Điểm HIGH và MEDIUM phản ánh khác biệt giữa hai lượt trên cùng ảnh; chưa có đáp án chuẩn cho điểm phối đồ. Lượt EN chưa có dữ liệu để đánh giá việc phân biệt đôi giày trong ảnh với Form Trainer. Prompt và cấu hình ứng dụng chưa đổi. Không có biến môi trường xác thực Gemini API được cấu hình, nên chưa có kết quả API trực tiếp.

## A/B prompt ngắn với cùng model

Giữ GPT-5.6 Luna ở mức low, cùng ảnh, Form Trainer, danh sách ứng viên, JSON Schema và thời gian chờ riêng của phép thử. Bản thử yêu cầu đánh giá theo dữ liệu của mẫu giày đang xem, đúng hai lý do ngắn và một hành động phối đồ. Thời gian tính từ lúc gửi đến khi kết quả lên storefront. Thứ tự chạy là VI gốc, VI ngắn, EN ngắn, EN gốc.

| Ảnh demo | Prompt gốc | Prompt ngắn | JSON trả về |
| --- | --- | --- | --- |
| Jeans (VI) | 26,291 giây | 21,294 giây | 618 → 386 ký tự |
| Đồ chạy bộ (EN) | 17,409 giây | 14,268 giây | 563 → 330 ký tự |

Cả bốn lượt trả HTTP 200 và ANALYZED. Hai bản prompt cùng điểm LOW cho jeans và HIGH cho đồ chạy, với mã gợi ý trong danh mục. Bản ngắn tránh gán màu đôi giày trong ảnh cho Form Trainer. Mô tả tiếng Anh cũng ít chi tiết hơn, chỉ còn nhận diện trang phục chạy bộ và quần short. Hai cặp đều nhanh hơn khoảng 18–19% nhưng vẫn trên mục tiêu 8 giây. Kết quả cần thêm mẫu để tách ảnh hưởng của prompt khỏi độ dao động của Codex CLI và nhà cung cấp. Prompt ngắn chỉ dùng trong kịch bản thử. [Kết quả A/B](../artifacts/shopper-review-20261201/styling-timing-chatgpt-prompt-ab-gpt-5.6-luna-low-report.json)

Trong khi AI xử lý, khách có thể chọn size thường dùng ngay tại màn chờ. Khi chuyển, trình duyệt hủy việc chờ request và bỏ qua kết quả đến muộn. Kiểm thử storefront mô phỏng phản hồi đến sau khi chuyển bước và xác nhận người dùng vẫn ở màn chọn size.

## Hai khách mua thử lại vào ngày 03/12/2026

Hai agent đóng vai khách mua độc lập trên storefront và SQL Server demo. Nhà cung cấp AI được giả lập với khoảng chờ 5 giây để đánh giá màn hình và thao tác trong lúc chờ. Mức muốn mua là nhận xét của từng persona. Phạm vi dừng trước thanh toán bên ngoài.

### Kiểm chứng màn chờ ở 320 px

Với Form Trainer, cảnh đồ thể thao hiện trong khoảng 0,28 giây tính từ thao tác gửi ảnh demo. Có thể đổi sang Chinos khi AI vẫn đang xử lý. Nút xem kết quả xuất hiện ở khoảng 5,99 giây và giữ focus trên lựa chọn Chinos. Ba nút chia thành hai hàng, ảnh không tràn ngang, còn đoạn mẹo hơi dài ở cột chữ hẹp. Đây là bằng chứng về giao diện với độ trễ giả lập. [Ảnh khi đang chờ](../artifacts/shopper-review-20261201/shopper-retest-320-waiting.png) · [Số đo](../artifacts/shopper-review-20261201/shopper-retest-320-report.json)

### Khách ưu tiên ngân sách

**Mức muốn mua 8/10.** Khách so Lite Runner với Form Trainer, mở ảnh mặt trên và đế của Lite Runner, rồi chọn Lite Runner EU 41. Hình riêng cho từng mẫu và thông tin phom Regular/Wide giúp khách dễ chốt. Bộ lọc so sánh khác biệt vẫn đưa cả chuỗi thuộc tính vào cùng một dòng, nên phần vật liệu khác nhau cần đọc kỹ mới thấy. [So sánh](../artifacts/shopper-review-20261201/value-retest-budget-differences.png) · [Ảnh đế](../artifacts/shopper-review-20261201/value-retest-outsole.png)

Giỏ khách báo tiền hàng 1.290.000 ₫, phí giao 80.000 ₫ và tổng trước ưu đãi 1.370.000 ₫. Sau đăng nhập, sản phẩm còn nguyên, nhưng giỏ mặc định lại nhận tại cửa hàng. Chuyển trở lại giao hàng thì cả tỉnh/thành, quận/huyện và phường/xã đều trống. Agent đã lặp lại hiện tượng; sau đó tự chọn nhận tại cửa hàng, xem địa chỉ và tạo đơn demo chờ thanh toán với tổng 1.290.000 ₫. Agent kiểm tra trang đơn, chỉ thấy hành động thanh toán hoặc làm mới trạng thái, nên đơn thử được giữ ở trạng thái chờ hết hạn theo luồng demo. [Báo phí trước đăng nhập](../artifacts/shopper-review-20261201/value-retest-guest-quote.png) · [Khu vực bị đặt lại](../artifacts/shopper-review-20261201/value-retest-delivery-reset.png) · [Đơn demo](../artifacts/shopper-review-20261201/value-retest-pending-order.png)

### Khách mua theo phong cách trên mobile

Khách chọn lối **Giày trắng đi làm**, mở Court Classic và tự đổi Jeans, Chinos, Đồ thể thao khi ảnh demo đang được xử lý. Cả ba ảnh tải và mẹo thay đổi theo lựa chọn. Thời gian từ gửi đến trạng thái sẵn sàng là khoảng 5,18 giây với AI giả lập. Khách đánh giá 8/10 tại trang sản phẩm, 8,5/10 khi xem ảnh Chinos và 8/10 sau kết quả giả lập vì lời khuyên chung và mẫu thay thế đắt hơn. Ảnh Chinos cụ thể, hợp mục đích đi làm. Trong khi đó giày chạy đen trong thẻ Đồ thể thao vẫn khiến khách khựng lại trên trang Court Classic dù có nhãn minh họa. Thanh chọn size và nút so sánh rỗng cũng cạnh tranh với thẻ trên màn nhỏ. [Đang chờ với Chinos](../artifacts/shopper-review-20261201/style-retest-wait-chinos.png) · [Ảnh Đồ thể thao](../artifacts/shopper-review-20261201/style-retest-wait-sports.png)

Mức muốn mua lên 9/10 khi thấy tổng giao hàng 1.570.000 ₫, trong đó có 80.000 ₫ phí giao. Sau đăng ký, sản phẩm vẫn ở trong giỏ nhưng lựa chọn giao hàng chuyển về nhận tại cửa hàng. Khách tiếp tục theo luồng nhận tại cửa hàng và tạo đơn demo 1.341.000 ₫ sau ưu đãi tự động. SQL demo xác nhận lần thanh toán giả lập SUCCEEDED và đơn PAID. Màn xác nhận chưa được thấy vì callback mặc định về cổng 5173, trong khi phiên thử mở tại 5179, và trình duyệt chặn điều hướng khác origin. Không có thanh toán bên ngoài. Trên mobile sau đăng nhập, mục “Ưu đãi của tôi” bị cắt một phần ở mép phải. [Báo cáo agent mobile](../artifacts/shopper-review-20261201/style-retest-report.md) · [Ảnh báo giá nhận tại cửa hàng](../artifacts/shopper-review-20261201/style-retest-pickup-quote.png)

### Ưu tiên sau lượt review

1. Giữ lựa chọn giao hàng và mã khu vực qua đăng nhập hoặc đăng ký. Sau xác thực, lấy báo giá mới từ máy chủ và cho khách xác nhận giá cùng ưu đãi.
2. Giữ thẻ ảnh trong lúc chờ. Với ảnh minh họa khác mẫu đang xem, ưu tiên cảnh phù hợp nhóm giày hoặc làm rõ mẫu minh họa ngay gần ảnh.
3. Giảm các nút cạnh tranh trên mobile khi trợ lý đang mở. Thử giảm độ nổi bật của so sánh khi danh sách rỗng và rút mẹo cho màn 320 px.

## Khách mới thử trình chiếu ngày 03/12/2026

Agent mới đóng vai khách vội, ưu tiên giày hằng ngày vừa ngân sách, trên Chromium 390 px với AI giả lập cục bộ. Daily Canvas 990.000 ₫ được chấm 8/10 nhưng trang chỉ có gợi ý phối tĩnh. Lối gửi ảnh nằm bên trong trợ lý chọn cỡ, vốn bị ẩn khi mẫu không có hồ sơ cỡ. Kiểm chứng riêng bằng ảnh demo cho thấy API phối đồ của Daily Canvas trả HTTP 200/ANALYZED. Hai quan sát xác định vướng mắc ở chỗ mở tính năng trên giao diện. [Trang Daily Canvas](../artifacts/shopper-review-20261201/slideshow-independent-canvas-coverage.png) · [Đối chiếu API](../artifacts/shopper-review-20261201/slideshow-independent-daily-canvas-api.json)

Agent chuyển sang Form Trainer. Ảnh tự đổi từ kiểu thể thao sang Jeans ở 3,06 giây khi trạng thái vẫn đang xử lý. Chọn lại ảnh thể thao làm trình chiếu dừng, và nút lựa chọn giữ focus khi kết quả về ở 5,53 giây. Khách bấm mở kết quả, chọn EU 40 Đen/Cát và đưa mẫu 1.490.000 ₫ vào giỏ. Mức muốn mua nhích từ 6 lên 6,5/10, đủ để xem giỏ nhưng chưa muốn đặt. Ảnh giúp hình dung cách phối trọn bộ và cho khách việc để xem trong lúc chờ. [Ảnh đang trình chiếu](../artifacts/shopper-review-20261201/slideshow-independent-wait-slide.png) · [Giỏ hàng](../artifacts/shopper-review-20261201/slideshow-independent-cart.png) · [Kết quả đo](../artifacts/shopper-review-20261201/slideshow-independent-receipt.json)

Ưu tiên mở lối kiểm tra phối đồ cạnh thẻ phối nhanh, theo trạng thái AI sẵn sàng, để cô lập khỏi điều kiện hồ sơ cỡ của A4. Giữ nhịp trình chiếu hiện tại cho màn chờ. Lời khuyên và giá gợi ý ở lượt này do mock tạo ra, nên phạm vi đánh giá là giao diện và thao tác mua.

### Kiểm tra sau khi thêm lối mở trực tiếp

Nút **Kiểm tra phối đồ từ ảnh** xuất hiện trong thẻ phối nhanh khi dịch vụ báo sẵn sàng. Ở Daily Canvas, Chromium 390 px mở trực tiếp màn gửi ảnh, gửi ảnh demo và mở kết quả **ANALYZED** từ AI giả lập. Đóng màn gửi ảnh trả focus về nút đã mở. Từ kết quả, **Chọn kích cỡ** đưa khách về bộ chọn size của sản phẩm. Luồng Form Trainer và tình huống hết thời gian chờ cũng được chạy lại. [Nút trên Daily Canvas](../artifacts/shopper-review-20261201/daily-canvas-outfit-entry-mobile.png) · [Biên nhận demo](../artifacts/shopper-review-20261201/styling-timing-mock-wait-report.json)
