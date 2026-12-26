-- 帖子缓存重建互斥锁释放脚本（C-14）
-- KEYS[1] = post:rebuild:lock:{postId}   重建互斥锁（String，value=instanceId:uuid）
-- ARGV[1] = 当前持有者标识（instanceId:uuid）
-- 仅当锁值仍属于当前持有者才删除，避免锁过期被他人获取后误删他人锁
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
else
    return 0
end
