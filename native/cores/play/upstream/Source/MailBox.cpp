#include "MailBox.h"

bool CMailBox::IsPending() const
{
	return m_pending.load(std::memory_order_acquire);
}

void CMailBox::WaitForCall()
{
	std::unique_lock callLock(m_callMutex);
	while(!IsPending())
	{
		m_waitCondition.wait(callLock);
	}
}

void CMailBox::WaitForCall(unsigned int timeOut)
{
	std::unique_lock callLock(m_callMutex);
	if(IsPending()) return;
	m_waitCondition.wait_for(callLock, std::chrono::milliseconds(timeOut));
}

void CMailBox::FlushCalls()
{
	SendCall([]() {}, true);
}

void CMailBox::SendCall(const FunctionType& function, bool waitForCompletion)
{
	std::future<void> future;
	bool wake;

	{
		MESSAGE message;
		message.function = function;

		if(waitForCompletion)
		{
			message.promise = std::make_unique<std::promise<void>>();
			future = message.promise->get_future();
		}

		std::lock_guard callLock(m_callMutex);
		wake = m_calls.empty();
		m_calls.push_back(std::move(message));
		m_pending.store(true, std::memory_order_release);
	}

	if(wake) m_waitCondition.notify_one();

	if(waitForCompletion)
	{
		future.wait();
	}
}

void CMailBox::SendCall(FunctionType&& function)
{
	bool wake;
	{
		MESSAGE message;
		message.function = std::move(function);

		std::lock_guard callLock(m_callMutex);
		wake = m_calls.empty();
		m_calls.push_back(std::move(message));
		m_pending.store(true, std::memory_order_release);
	}

	if(wake) m_waitCondition.notify_one();
}

void CMailBox::ReceiveCall()
{
	MESSAGE message;
	{
		std::lock_guard callLock(m_callMutex);
		if(!IsPending()) return;
		message = std::move(m_calls.front());
		m_calls.pop_front();
		m_pending.store(!m_calls.empty(), std::memory_order_release);
	}
	message.function();
	if(message.promise)
	{
		message.promise->set_value();
	}
}
