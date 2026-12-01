-- 筑梦家 · 装修小圈种子数据（20 个用户 / 50 条动态，头像与正文均不重复）
-- 其中 8 位用户使用真人风格头像（seed/avatars/userNN.jpg），12 条动态带实景配图（seed/posts/postNN.jpg），
-- 其余用户保留首字 SVG 头像、其余动态为纯文字。
-- 用法：mysql -uroot -p house_design < seed_community.sql
-- 可重复执行：先清理旧种子数据（评论点赞 → 帖子点赞 → 评论 → 帖子 → 用户）
-- 注意：本文件是 UTF-8，必须显式 SET NAMES，否则 mysql 客户端按 latin1 解析会导致中文双重编码

SET NAMES utf8mb4;

-- 1. 清理：种子用户产生的互动先删，避免残留逻辑外键
DELETE FROM t_comment_like
 WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%');
DELETE FROM t_comment_like
 WHERE comment_id IN (SELECT id FROM t_post_comment
                       WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%'));
DELETE FROM t_post_like
 WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%');
DELETE FROM t_post_like
 WHERE post_id IN (SELECT id FROM t_post
                    WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%'));
DELETE FROM t_post_comment
 WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%');
DELETE FROM t_post_comment
 WHERE post_id IN (SELECT id FROM t_post
                    WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%'));
DELETE FROM t_post
 WHERE user_id IN (SELECT id FROM t_user WHERE username LIKE 'seed_user%');
DELETE FROM t_user WHERE username LIKE 'seed_user%';

-- 2. 20 个种子用户（密码统一为 Seed@2026）
-- 头像为 COS 上的首字 SVG，20 张配色各不相同：seed/avatars/seed01.svg … seed20.svg
INSERT INTO t_user (username, email, password, nickname, avatar, created_at) VALUES
('seed_user01', 'seed01@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '林小满', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user01.jpg', NOW() - INTERVAL 60 DAY),
('seed_user02', 'seed02@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '周予安', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user02.jpg', NOW() - INTERVAL 59 DAY),
('seed_user03', 'seed03@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '陈木木', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed03.svg', NOW() - INTERVAL 58 DAY),
('seed_user04', 'seed04@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '苏晴', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user05.jpg', NOW() - INTERVAL 57 DAY),
('seed_user05', 'seed05@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '许一诺', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user07.jpg', NOW() - INTERVAL 56 DAY),
('seed_user06', 'seed06@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '顾清和', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user04.jpg', NOW() - INTERVAL 55 DAY),
('seed_user07', 'seed07@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '唐糖', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed07.svg', NOW() - INTERVAL 54 DAY),
('seed_user08', 'seed08@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '沈知夏', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed08.svg', NOW() - INTERVAL 53 DAY),
('seed_user09', 'seed09@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '陆星河', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user08.jpg', NOW() - INTERVAL 52 DAY),
('seed_user10', 'seed10@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '江晚晚', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed10.svg', NOW() - INTERVAL 51 DAY),
('seed_user11', 'seed11@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '何遇', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed11.svg', NOW() - INTERVAL 50 DAY),
('seed_user12', 'seed12@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '温言', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed12.svg', NOW() - INTERVAL 49 DAY),
('seed_user13', 'seed13@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '白桃', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed13.svg', NOW() - INTERVAL 48 DAY),
('seed_user14', 'seed14@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '宋时雨', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user03.jpg', NOW() - INTERVAL 47 DAY),
('seed_user15', 'seed15@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '方大同', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed15.svg', NOW() - INTERVAL 46 DAY),
('seed_user16', 'seed16@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '叶知秋', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed16.svg', NOW() - INTERVAL 45 DAY),
('seed_user17', 'seed17@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '程野', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/user06.jpg', NOW() - INTERVAL 44 DAY),
('seed_user18', 'seed18@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '赵小北', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed18.svg', NOW() - INTERVAL 43 DAY),
('seed_user19', 'seed19@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '吴桐', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed19.svg', NOW() - INTERVAL 42 DAY),
('seed_user20', 'seed20@housedesign.local', '$2b$10$GhdqU44kv1GijQBkyFS7luGxbeBlRFo8UE4kcV1pyoso1yWGgfJnm', '郑一一', 'https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/avatars/seed20.svg', NOW() - INTERVAL 41 DAY)
ON DUPLICATE KEY UPDATE nickname = VALUES(nickname), avatar = VALUES(avatar), password = VALUES(password), email = VALUES(email);

-- 3. 50 条动态（正文各不相同；纯文字，未配图，避免引用不存在的图片对象）
INSERT INTO t_post (user_id, content, images, created_at) VALUES
((SELECT id FROM t_user WHERE username = 'seed_user03'), '客厅毕业照：砸掉原来的隔墙，把阳台并进来，采光一下就不一样了。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post01.jpg"]', NOW() - INTERVAL 3 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user07'), '无主灯不是把灯全拆掉，而是把光分层：基础照明、重点照明、氛围照明各管一段。', NULL, NOW() - INTERVAL 9 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user12'), '厨房台面做了高低台，洗菜区高 5 公分，洗碗再也不用弓着背。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post02.jpg"]', NOW() - INTERVAL 15 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user18'), '买沙发前先量电梯和门洞，我家那张三米二的直排沙发差点就进不来。', NULL, NOW() - INTERVAL 22 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user05'), '卫生间防水做完一定做 48 小时闭水试验，楼下邻居的吊顶比工期重要。', NULL, NOW() - INTERVAL 30 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user09'), '全屋通铺木地板之后，小户型视觉上真的能大一圈。', NULL, NOW() - INTERVAL 38 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user14'), '收纳不是柜子越多越好，先算清楚家里到底有多少东西，再定尺寸。', NULL, NOW() - INTERVAL 46 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user01'), '奶油风最容易翻车的是色差，墙漆、柜门、沙发要拿同一块色卡比对。', NULL, NOW() - INTERVAL 54 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user16'), '餐边柜中间留空 40 公分，咖啡机和热水壶才放得下，别问我怎么知道的。', NULL, NOW() - INTERVAL 62 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user11'), '老房改造第一步不是拆，是查水电。我家电线还是铝芯的，全部换新才敢住。', NULL, NOW() - INTERVAL 70 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user20'), '儿童房的柜子一律固定上墙，家具尽量选圆角，安全永远排在好看前面。', NULL, NOW() - INTERVAL 78 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user04'), '卫生间三平米也能做干湿分离，洗手台外移之后早上洗漱不打架了。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post03.jpg"]', NOW() - INTERVAL 86 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user08'), '工业风不是水泥墙加铁架子，灯光色温不对，整个空间会像仓库。', NULL, NOW() - INTERVAL 94 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user13'), '定制柜一定要给燃气表和阀门留检修口，封死以后出了问题很麻烦。', NULL, NOW() - INTERVAL 102 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user19'), '阳台封窗之后做了洗衣区加晾晒区，家务动线短了一半。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post04.jpg"]', NOW() - INTERVAL 110 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user02'), '次卧改书房，玻璃隔断加百叶帘，采光和隐私都能兼顾。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post05.jpg"]', NOW() - INTERVAL 118 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user06'), '岩板台面好看，但边角一定要做圆角处理，磕一下是真的疼。', NULL, NOW() - INTERVAL 126 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user15'), '开放式厨房真香，前提是油烟机风量够，不然客厅里全是味道。', NULL, NOW() - INTERVAL 134 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user10'), '窗帘做满墙，房间视觉上能大一圈，这个钱花得值。', NULL, NOW() - INTERVAL 142 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user17'), '阁楼改卧室先做保温层，不然冬天真的冷到睡不着。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post10.jpg"]', NOW() - INTERVAL 150 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user03'), '餐厅换成了圆桌，四口人夹菜不用站起来，比长桌实用太多。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post06.jpg"]', NOW() - INTERVAL 160 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user18'), '玄关做了换鞋凳加挂衣区，回家第一件事终于不用手忙脚乱。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post07.jpg"]', NOW() - INTERVAL 170 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user07'), '灯光色温别全屋 4000K，客厅 3500 更柔和，卧室 3000 更好睡。', NULL, NOW() - INTERVAL 180 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user12'), '厨房动线按洗、切、炒的顺序排，做饭效率能差出一倍。', NULL, NOW() - INTERVAL 190 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user05'), '马桶移位超过 10 公分就要慎重，管道坡度不够，后期很容易堵。', NULL, NOW() - INTERVAL 200 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user09'), '书桌靠窗也要避开正对窗，屏幕反光看一天，眼睛会废。', NULL, NOW() - INTERVAL 210 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user14'), '洞洞板承重看墙体，轻体墙必须先加固再上板。', NULL, NOW() - INTERVAL 220 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user01'), '装修合同一定要写清增项规则和付款节点，不然结算时很容易超预算。', NULL, NOW() - INTERVAL 230 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user16'), '主卫做了壁龛，洗发水终于不用堆在地上，打扫也省事。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post11.jpg"]', NOW() - INTERVAL 240 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user11'), '找人做木工一定要看现场样板，照片和实物差得很远。', NULL, NOW() - INTERVAL 250 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user20'), '儿童房刷了可擦洗墙漆，留了一整面涂鸦墙，孩子画得停不下来。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post09.jpg"]', NOW() - INTERVAL 260 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user04'), '租房改造优先买能带走的：地毯、灯具、挂画，搬家还能继续用。', NULL, NOW() - INTERVAL 275 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user08'), '红砖墙建议真砖薄贴，比壁纸质感好太多，就是工费贵一些。', NULL, NOW() - INTERVAL 290 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user13'), '厨房抽屉做了分隔，锅具和餐具各归各位，找东西不用翻半天。', NULL, NOW() - INTERVAL 305 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user19'), '阳台养了两只猫，做了猫爬架和晒太阳的垫子，它们比我还爱这个家。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post12.jpg"]', NOW() - INTERVAL 320 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user02'), '主卧床头用了木饰面，比墙纸耐看，也不容易翘边。', NULL, NOW() - INTERVAL 335 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user06'), '客厅没做复杂吊顶，只走了一圈石膏线，层高显高不少。', NULL, NOW() - INTERVAL 350 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user15'), '卫生间装了电热毛巾架，梅雨季毛巾终于不潮了。', NULL, NOW() - INTERVAL 365 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user10'), '侘寂风不是空，是留白加质感，微水泥墙面配亚麻沙发很耐看。', '["https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/seed/posts/post08.jpg"]', NOW() - INTERVAL 380 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user17'), '悬浮床很好看，但一定要先确认承重方式和安装工艺。', NULL, NOW() - INTERVAL 395 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user03'), '新中式餐厅落地：圆桌配藤编椅，木作找本地工厂定制，性价比很高。', NULL, NOW() - INTERVAL 410 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user18'), '小书房用了折叠桌，不用时收起来，空间灵活很多。', NULL, NOW() - INTERVAL 425 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user07'), '全屋灯光做了三组回路，晚上只开氛围灯，电费也省了不少。', NULL, NOW() - INTERVAL 440 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user12'), '厨房转角做了拉篮，调料瓶终于不堆在台面上了。', NULL, NOW() - INTERVAL 455 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user05'), '淋浴房玻璃建议贴防爆膜，这笔钱别省。', NULL, NOW() - INTERVAL 470 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user09'), '整墙书柜进深 30 公分就够了，太深反而浪费空间。', NULL, NOW() - INTERVAL 485 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user14'), '日式收纳做了一半，抽屉和隔板都按物品尺寸定制，打开就治愈。', NULL, NOW() - INTERVAL 500 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user01'), '木地板要留伸缩缝，门口位置记得做收边条。', NULL, NOW() - INTERVAL 515 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user16'), '养宠家庭沙发底下要留够扫地机器人的高度，不然天天手动清。', NULL, NOW() - INTERVAL 530 HOUR),
((SELECT id FROM t_user WHERE username = 'seed_user11'), '预算有限就先做硬装基础，软装可以慢慢添，别一次把钱花完。', NULL, NOW() - INTERVAL 545 HOUR);
