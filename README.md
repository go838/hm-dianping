# 黑马点评 · 本地生活与探店社区

从首页搜索一家店，浏览探店笔记，领取限时优惠券，再把自己的体验分享给关注者。这个项目基于黑马点评课程案例改进，适合在本地练习 Redis 数据结构、缓存和数据库事务。

> 本仓库提供源码和本地演示数据，未部署到公网。验证码通过开发控制台查看，优惠券不涉及真实支付或核销。请勿使用真实个人信息测试。

## 核心功能

| 场景 | 实现方式 |
| --- | --- |
| 账号与签到 | Redis 保存验证码和会话，Lua 原子校验并消费验证码。按月写入 Bitmap，从今天向前统计连续签到天数。 |
| 商铺发现 | 按名称搜索、分类分页、详情缓存。已有 GEO 索引时可按距离排序，无索引时回退到数据库分类查询。 |
| 探店社区 | 上传 JPG 或 PNG，关联商铺并发布笔记。支持点赞、关注、共同关注和关注动态滚动分页。 |
| 限时抢券 | 数据库条件更新检查活动期和库存，唯一索引限制同一用户每券一单。Redis 生成订单号，接口以字符串返回，避免浏览器丢失精度。 |

### 为什么改用同步下单

原练习代码写入 Redis Stream 后没有启动消费端，还生成了两个不同的订单号。当前实现将扣库存与写订单放在一个 MySQL 事务内。若出现重复订单或写入失败，整个事务回滚。接口成功时返回已落库的订单号。该方案侧重演示一致性，未做生产吞吐量评估。

## 本地启动

准备 JDK 8、Maven 3.9、MySQL 8、Redis 6.2 以上和 Nginx。前端使用 Vue 2、Element UI 和 Axios 的静态文件，无需 npm。以下以 Windows PowerShell 为例。

### 1. 获取源码

~~~powershell
git clone https://github.com/go838/hm-dianping.git
cd hm-dianping
redis-cli ping
mysql --default-character-set=utf8mb4 -u root -p
~~~

Redis 应返回 PONG。请使用独立的本地 Redis 实例，以免与其他项目的缓存键冲突。

### 2. 导入全新数据库

在上一步打开的 MySQL 命令行执行。如果已有同名数据库，请换用独立实例，避免覆盖历史数据。初始化脚本只用于空库。

~~~sql
CREATE DATABASE heimadianping CHARACTER SET utf8mb4;
USE heimadianping;
SOURCE backend/src/main/resources/db/hmdp.sql
EXIT
~~~

样例包含 14 家店铺、4 篇笔记和两位虚构作者。1 号店的限时体验券初始库存为 10 张，自导入起有效 30 天。部分商铺图片依赖外部地址。

### 3. 启动后端

在仓库根目录打开 PowerShell。数据库账号默认 root，连接本机 3306，Redis 默认连接本机 6379。可通过 DB_USER、DB_HOST、DB_PORT、REDIS_HOST、REDIS_PORT 和 REDIS_PASSWORD 覆盖。

~~~powershell
$env:DB_PASSWORD = (Get-Credential -UserName root -Message "输入本地数据库密码").GetNetworkCredential().Password
$env:HMDP_LOGIN_LOG = "DEBUG"
cd backend
mvn clean package
java -jar target/hm-dianping-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1
~~~

保持后端工作目录为 backend，图片默认写入 ../frontend/imgs。也可设置 HMDP_IMAGES 为相应绝对路径。仅本地测试开启验证码调试日志，默认不打印验证码。

### 4. 启动前端

另开 PowerShell，进入仓库根目录。将下面的安装路径换成自己的 Nginx 目录。配置使用仓库作为运行前缀，前端监听 18080，/api/ 自动转发到后端 8081。

~~~powershell
$nginx = "C:/nginx"
Copy-Item "$nginx/conf/mime.types" ./mime.types
New-Item -ItemType Directory -Force logs,temp | Out-Null
$prefix = (Get-Location).Path.Replace('\','/') + '/'
& "$nginx/nginx.exe" -p $prefix -c nginx.conf -t
& "$nginx/nginx.exe" -p $prefix -c nginx.conf
~~~

打开 [本地首页](http://127.0.0.1:18080/)，建议切换到手机视图。停止前端时在同一目录执行以下命令。

~~~powershell
& "$nginx/nginx.exe" -p $prefix -c nginx.conf -s quit
~~~

## 验收步骤

1. 搜索店名并进入详情，确认空缓存也能读到商铺。
2. 用测试手机号申请验证码，在后端控制台查看六位数字，登录后进入个人页签到。重复签到不增加天数。
3. 打开 [1 号店](http://127.0.0.1:18080/shop-detail.html?id=1)，领取限时券。重复提交后检查订单数及库存。
4. 发布带图笔记，使用另一个浏览器会话登录第二个测试用户，关注作者后让作者再发布一篇，检查关注动态。
5. 退出后再次访问个人页，确认需要重新登录。

~~~sql
SELECT id, user_id, voucher_id FROM tb_voucher_order WHERE voucher_id = 2;
SELECT stock FROM tb_seckill_voucher WHERE voucher_id = 2;
~~~

在 backend 目录执行 mvn test 可运行连续签到和订单回归测试。原课程压测与缓存预热测试会写入外部 Redis，默认关闭。

## 使用范围

此版本保留学习案例的技术栈，未接入真实短信、支付、商家后台或线上运维。商铺和优惠券管理写接口默认关闭。若要上线，应先升级旧依赖、配置独立凭据与 HTTPS，并补充权限审计、内容审核和压力测试。课程素材和第三方组件的权利归各自权利人所有。
